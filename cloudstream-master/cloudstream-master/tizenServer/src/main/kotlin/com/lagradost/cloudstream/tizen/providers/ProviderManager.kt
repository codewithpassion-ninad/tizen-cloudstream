package com.lagradost.cloudstream.tizen.providers

import com.lagradost.cloudstream.tizen.TizenPluginManager
import com.lagradost.cloudstream.tizen.api.JellyfinConfigPayload
import com.lagradost.cloudstream.tizen.api.ProviderKindMapping
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeBridge
import com.lagradost.cloudstream.tizen.api.ProviderRuntimeStatus
import com.lagradost.cloudstream.tizen.api.ProviderTestResult
import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.db.ProviderRegistryRecord
import com.lagradost.cloudstream.tizen.db.Repositories
import com.lagradost.cloudstream.tizen.playback.SourceRanker
import com.lagradost.cloudstream.tizen.playback.SourceRankingResult
import com.lagradost.cloudstream.tizen.security.Redactor
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

data class ProviderCatalogSection(
    val id: String,
    val title: String,
    val kind: String,
    val providerId: String,
    val items: List<MediaResult>
)

data class ProviderWarning(
    val providerId: String,
    val status: String,
    val message: String
)

data class HomeCatalogResult(
    val sections: List<ProviderCatalogSection>,
    val partialResults: Boolean = false,
    val warnings: List<ProviderWarning> = emptyList()
)

data class ProviderSearchResult(
    val items: List<MediaResult>,
    val hasMore: Boolean = false,
    val partialResults: Boolean = false,
    val warnings: List<ProviderWarning> = emptyList(),
    val rawItems: List<MediaResult> = items
)

class ProviderManager(
    private val config: ServerConfig,
    private val repositories: Repositories,
    ssrfValidator: SsrfValidator? = null,
    private val okHttpClient: OkHttpClient = defaultProviderOkHttpClient(),
    private val perProviderParallelism: Int = DEFAULT_PARALLELISM,
    private val providerTimeoutMs: Long = DEFAULT_PROVIDER_TIMEOUT_MS,
    private val failureThreshold: Int = CircuitBreaker.DEFAULT_FAILURE_THRESHOLD,
    private val openDurationMs: Long = CircuitBreaker.DEFAULT_OPEN_DURATION_MS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val openSourcesFactory: (OkHttpClient, SsrfValidator) -> MediaProvider = { client, validator ->
        OpenSourcesProvider(okHttpClient = client, ssrfValidator = validator)
    },
    private val jellyfinFactory: (JellyfinConfigPayload, String, OkHttpClient, SsrfValidator) -> MediaProvider =
        { payload, displayName, client, validator ->
            JellyfinProvider(
                config = payload,
                name = displayName,
                okHttpClient = client,
                ssrfValidator = validator
            )
        },
    private val onAllowlistedHostsChanged: (Set<String>) -> Unit = {},
    private val homeProviderTimeoutMs: Long = DEFAULT_HOME_PROVIDER_TIMEOUT_MS,
    private val overallHomeDeadlineMs: Long = DEFAULT_HOME_DEADLINE_MS,
    private val liveTvFactory: (() -> LiveTvConfig?, OkHttpClient, SsrfValidator) -> MediaProvider =
        { cfgProvider, client, validator ->
            LiveTvProvider(
                configProvider = cfgProvider,
                okHttpClient = client,
                ssrfValidator = validator
            )
        }
) : ProviderRuntimeBridge {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val dynamicJellyfinHosts = AtomicReference<Set<String>>(emptySet())

    val ssrfValidator: SsrfValidator = ssrfValidator ?: SsrfValidator(
        allowlistedLocalHosts = { currentAllowlistedLocalHosts() }
    )

    internal val httpClient: OkHttpClient
        get() = okHttpClient

    private data class ManagedProvider(
        val provider: ProviderDescriptor,
        val enabled: Boolean,
        val dispatcher: CoroutineDispatcher,
        val circuitBreaker: CircuitBreaker
    )

    private val managedProviders = ConcurrentHashMap<String, ManagedProvider>()
    private val dispatchers = ConcurrentHashMap<String, CoroutineDispatcher>()
    private val circuitBreakers = ConcurrentHashMap<String, CircuitBreaker>()
    private val configErrors = ConcurrentHashMap<String, String>()

    init {
        loadAllFromRegistry()
    }

    fun currentAllowlistedLocalHosts(): Set<String> {
        val staticHosts = config.allowlistedLocalHosts.map(SsrfValidator::normalizeHost).filter { it.isNotBlank() }
        val jellyfinHosts = dynamicJellyfinHosts.get()
        return (staticHosts + jellyfinHosts).toSet()
    }

    fun loadAllFromRegistry() {
        val records = repositories.providers.listProviders().associateBy { it.id }

        // Ensure OpenSources is always registered
        val openRecord = records[OpenSourcesProvider.PROVIDER_ID]
        val openEnabled = openRecord?.enabled ?: true
        val openBreaker = getOrCreateBreaker(OpenSourcesProvider.PROVIDER_ID, openRecord)
        val openDispatcher = getOrCreateDispatcher(OpenSourcesProvider.PROVIDER_ID)
        managedProviders[OpenSourcesProvider.PROVIDER_ID] = ManagedProvider(
            provider = openSourcesFactory(okHttpClient, ssrfValidator),
            enabled = openEnabled,
            dispatcher = openDispatcher,
            circuitBreaker = openBreaker
        )

        // Load Jellyfin if configured in provider_registry
        records[JellyfinProvider.PROVIDER_ID]?.let { jfRecord ->
            applyJellyfinRecord(jfRecord)
        } ?: run {
            dynamicJellyfinHosts.set(emptySet())
            onAllowlistedHostsChanged(currentAllowlistedLocalHosts())
        }

        // Load Live TV (authorized M3U) if enabled via feature flag
        applyLiveTvConfig(records[LiveTvProvider.PROVIDER_ID])

        // Load installed CloudStream .jar/.cs3 plugins from dataDir/plugins when enabled
        if (config.featureFlags.enableCloudStreamPlugins) {
            val pluginsDir = File(config.dataDir, "plugins")
            if (pluginsDir.exists() && pluginsDir.listFiles()?.isNotEmpty() == true) {
                TizenPluginManager.init(pluginsDir, config.dataDir)
                syncCloudStreamPlugins(records, pluginsDir)
            }
        }
    }

    fun syncCloudStreamPlugins(
        existingRecords: Map<String, ProviderRegistryRecord>? = null,
        pluginsDir: File = File(config.dataDir, "plugins")
    ) {
        if (!config.featureFlags.enableCloudStreamPlugins) return
        val records = existingRecords ?: repositories.providers.listProviders().associateBy { it.id }
        TizenPluginManager.providersForPluginsDir(pluginsDir).forEach { api ->
            val pid = CloudStreamCompatProvider.toProviderId(api.name)
            val rec = records[pid]
            val enabled = rec?.enabled ?: true
            registerProvider(CloudStreamCompatProvider(api, pid), enabled = enabled)
        }
    }

    /**
     * Allows tests or extensions to register an additional provider with its own isolated dispatcher & circuit breaker.
     */
    fun registerProvider(provider: ProviderDescriptor, enabled: Boolean = true) {
        val breaker = getOrCreateBreaker(provider.id, repositories.providers.getProvider(provider.id))
        val dispatcher = getOrCreateDispatcher(provider.id)
        managedProviders[provider.id] = ManagedProvider(
            provider = provider,
            enabled = enabled,
            dispatcher = dispatcher,
            circuitBreaker = breaker
        )
    }

    fun getProvider(providerId: String): MediaProvider? {
        val entry = managedProviders[providerId] ?: return null
        return if (entry.enabled) entry.provider as? MediaProvider else null
    }

    fun getPersonalLibraryProviders(): List<PersonalLibraryProvider> {
        return managedProviders.values
            .filter { it.enabled && ProviderCapability.PERSONAL_LIBRARY in it.provider.capabilitySet }
            .mapNotNull { it.provider as? PersonalLibraryProvider }
    }

    fun getPersonalLibraryProvider(providerId: String): PersonalLibraryProvider? {
        val entry = managedProviders[providerId] ?: return null
        if (!entry.enabled) return null
        return entry.provider as? PersonalLibraryProvider
    }

    fun getEnabledCatalogProviders(): List<CatalogProvider> {
        return managedProviders.values
            .filter { it.enabled && ProviderCapability.CATALOG in it.provider.capabilitySet }
            .mapNotNull { it.provider as? CatalogProvider }
    }

    fun getCircuitBreaker(providerId: String): CircuitBreaker? = circuitBreakers[providerId]

    override fun listStatuses(): List<ProviderRuntimeStatus> {
        val dbRecords = repositories.providers.listProviders().associateBy { it.id }
        val allIds = (dbRecords.keys + managedProviders.keys + configErrors.keys).distinct().sorted()
        return allIds.mapNotNull { id ->
            val rec = dbRecords[id]
            val managed = managedProviders[id]
            val breakerSnap = circuitBreakers[id]?.snapshot()
            val configErr = configErrors[id]
            val isLiveTvFlagOff = id == LiveTvProvider.PROVIDER_ID && !config.featureFlags.enableLiveTv
            val caps = managed?.provider?.capabilitySet?.map { it.name }?.sorted()
                ?: if (id == "tmdb") listOf(ProviderCapability.METADATA_ENRICHMENT.name) else emptyList()
            when {
                rec != null -> {
                    val effectiveEnabled = if (isLiveTvFlagOff) false else (managed?.enabled ?: rec.enabled)
                    val rawHealth = breakerSnap?.healthStatus ?: rec.healthStatus
                    val effectiveHealth = when {
                        isLiveTvFlagOff -> CircuitBreaker.STATUS_DISABLED
                        configErr != null -> CircuitBreaker.STATUS_CONFIG_ERROR
                        !effectiveEnabled && rawHealth == CircuitBreaker.STATUS_HEALTHY -> CircuitBreaker.STATUS_DISABLED
                        else -> rawHealth
                    }
                    ProviderRuntimeStatus(
                        id = rec.id,
                        name = managed?.provider?.name ?: rec.name,
                        kind = managed?.provider?.kind?.name ?: ProviderKindMapping.fromAdapterType(rec.adapterType),
                        enabled = effectiveEnabled,
                        healthStatus = effectiveHealth,
                        failureCount = breakerSnap?.failureCount ?: rec.failureCount,
                        lastError = if (isLiveTvFlagOff) null else (configErr ?: breakerSnap?.lastError ?: rec.lastError),
                        capabilities = caps
                    )
                }
                managed != null -> {
                    val effectiveEnabled = if (isLiveTvFlagOff) false else managed.enabled
                    val rawHealth = breakerSnap?.healthStatus ?: CircuitBreaker.STATUS_HEALTHY
                    val effectiveHealth = when {
                        isLiveTvFlagOff -> CircuitBreaker.STATUS_DISABLED
                        configErr != null -> CircuitBreaker.STATUS_CONFIG_ERROR
                        !effectiveEnabled && rawHealth == CircuitBreaker.STATUS_HEALTHY -> CircuitBreaker.STATUS_DISABLED
                        else -> rawHealth
                    }
                    ProviderRuntimeStatus(
                        id = managed.provider.id,
                        name = managed.provider.name,
                        kind = managed.provider.kind.name,
                        enabled = effectiveEnabled,
                        healthStatus = effectiveHealth,
                        failureCount = breakerSnap?.failureCount ?: 0,
                        lastError = if (isLiveTvFlagOff) null else (configErr ?: breakerSnap?.lastError),
                        capabilities = caps
                    )
                }
                configErr != null -> {
                    ProviderRuntimeStatus(
                        id = id,
                        name = if (id == LiveTvProvider.PROVIDER_ID) config.liveTvPlaylistName.ifBlank { "Live TV" } else id,
                        kind = if (id == LiveTvProvider.PROVIDER_ID) ProviderKind.OFFICIAL_API.name else ProviderKindMapping.fromAdapterType(id),
                        enabled = false,
                        healthStatus = if (isLiveTvFlagOff) CircuitBreaker.STATUS_DISABLED else CircuitBreaker.STATUS_CONFIG_ERROR,
                        failureCount = breakerSnap?.failureCount ?: 0,
                        lastError = if (isLiveTvFlagOff) null else configErr,
                        capabilities = caps
                    )
                }
                else -> null
            }
        }
    }

    override suspend fun reloadProvider(id: String): ProviderRuntimeStatus? {
        val rec = repositories.providers.getProvider(id)
        when (id) {
            OpenSourcesProvider.PROVIDER_ID -> {
                val enabled = rec?.enabled ?: true
                val breaker = getOrCreateBreaker(id, rec)
                val dispatcher = getOrCreateDispatcher(id)
                managedProviders[id] = ManagedProvider(
                    provider = openSourcesFactory(okHttpClient, ssrfValidator),
                    enabled = enabled,
                    dispatcher = dispatcher,
                    circuitBreaker = breaker
                )
            }
            JellyfinProvider.PROVIDER_ID -> {
                if (rec == null) {
                    managedProviders.remove(id)
                    configErrors.remove(id)
                    dynamicJellyfinHosts.set(emptySet())
                    onAllowlistedHostsChanged(currentAllowlistedLocalHosts())
                } else {
                    applyJellyfinRecord(rec)
                }
            }
            LiveTvProvider.PROVIDER_ID -> {
                applyLiveTvConfig(rec)
            }
            else -> {
                if (rec != null) {
                    val existing = managedProviders[id]
                    if (existing != null) {
                        managedProviders[id] = existing.copy(enabled = rec.enabled)
                    }
                }
            }
        }
        return listStatuses().firstOrNull { it.id == id }
    }

    override suspend fun resetCircuitBreaker(id: String): ProviderRuntimeStatus? {
        configErrors.remove(id)
        val breaker = circuitBreakers[id]
        if (breaker != null) {
            breaker.reset()
        } else {
            repositories.providers.resetHealth(id)
        }
        return listStatuses().firstOrNull { it.id == id }
    }

    override suspend fun testProvider(id: String): ProviderTestResult {
        val entry = managedProviders[id]
        if (entry == null) {
            val rec = repositories.providers.getProvider(id)
                ?: return ProviderTestResult(id = id, ok = false, message = "Provider '$id' not found")
            val err = configErrors[id]
            return ProviderTestResult(
                id = id,
                ok = false,
                message = err ?: "Provider '$id' is not active (enabled=${rec.enabled})"
            )
        }
        if (!entry.enabled) {
            return ProviderTestResult(id = id, ok = false, message = "Provider '$id' is disabled")
        }

        val start = clock()
        return try {
            val msg = withContext(entry.dispatcher) {
                withTimeout(providerTimeoutMs) {
                    entry.provider.healthCheck()
                }
            }
            val elapsed = (clock() - start).coerceAtLeast(0L)
            entry.circuitBreaker.recordSuccess()
            ProviderTestResult(id = id, ok = true, message = msg, latencyMs = elapsed)
        } catch (tce: TimeoutCancellationException) {
            val elapsed = (clock() - start).coerceAtLeast(0L)
            val msg = "Timed out after ${providerTimeoutMs}ms"
            entry.circuitBreaker.recordFailure(msg)
            ProviderTestResult(id = id, ok = false, message = msg, latencyMs = elapsed)
        } catch (ce: CancellationException) {
            throw ce
        } catch (auth: JellyfinAuthException) {
            val elapsed = (clock() - start).coerceAtLeast(0L)
            val redacted = Redactor.redact(auth.message ?: "Authentication failed (${auth.statusCode})")
            entry.circuitBreaker.recordAuthFailure(redacted)
            ProviderTestResult(id = id, ok = false, message = redacted, latencyMs = elapsed)
        } catch (t: Throwable) {
            val elapsed = (clock() - start).coerceAtLeast(0L)
            val redacted = Redactor.redact(t.message ?: t::class.simpleName ?: "Test failed")
            entry.circuitBreaker.recordFailure(redacted)
            ProviderTestResult(id = id, ok = false, message = redacted, latencyMs = elapsed)
        }
    }

    suspend fun getHomeCatalogSections(): List<ProviderCatalogSection> =
        getHomeCatalogSectionsWithStatus().sections

    suspend fun getHomeCatalogSectionsWithStatus(): HomeCatalogResult {
        val effectiveProviderTimeout = minOf(providerTimeoutMs, homeProviderTimeoutMs).coerceAtLeast(50L)
        val effectiveDeadline = overallHomeDeadlineMs.coerceAtLeast(50L)

        val eligible = managedProviders.values.filter { entry ->
            if (!entry.enabled) return@filter false
            val catalog = entry.provider as? CatalogProvider ?: return@filter false
            if (ProviderCapability.CATALOG !in catalog.capabilitySet) return@filter false
            if (catalog.kind == ProviderKind.CLOUDSTREAM_COMPAT &&
                catalog.isVideoClipPlatform &&
                !config.featureFlags.enableCloudStreamHomeRails
            ) {
                return@filter false
            }
            true
        }

        if (eligible.isEmpty()) {
            return HomeCatalogResult(sections = emptyList())
        }

        val completedByProvider = ConcurrentHashMap<String, List<ProviderCatalogSection>>()
        val outcomeRecorded = ConcurrentHashMap.newKeySet<String>()
        val warnings = CopyOnWriteArrayList<ProviderWarning>()
        val partialFlag = AtomicBoolean(false)

        // Detach SupervisorJob() from the caller/request Job so an uninterruptible blocking I/O child
        // cannot hold open Ktor's request Job past effectiveDeadline, while still forwarding caller cancellation.
        val homeScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) homeScope.cancel()
        }
        try {
            val jobs = eligible.map { entry ->
                val pid = entry.provider.id
                val catalog = entry.provider as CatalogProvider
                pid to homeScope.launch {
                    if (!entry.circuitBreaker.allowRequest()) {
                        if (outcomeRecorded.add(pid)) {
                            partialFlag.set(true)
                            warnings += ProviderWarning(pid, CircuitBreaker.STATUS_CIRCUIT_OPEN, "Provider '$pid' circuit breaker is open")
                        }
                        return@launch
                    }
                    try {
                        val sections = withContext(entry.dispatcher) {
                            withTimeout(effectiveProviderTimeout) {
                                val categories = catalog.listCatalogCategories().take(MAX_HOME_CATEGORIES_PER_PROVIDER)
                                coroutineScope {
                                    categories.map { cat ->
                                        async {
                                            val page = catalog.getCatalog(cat.id, page = 1)
                                            if (page.items.isEmpty()) {
                                                null
                                            } else {
                                                ProviderCatalogSection(
                                                    id = "$pid:${cat.id}",
                                                    title = cat.title,
                                                    kind = catalog.kind.name,
                                                    providerId = pid,
                                                    items = page.items
                                                )
                                            }
                                        }
                                    }.awaitAll().filterNotNull()
                                }
                            }
                        }
                        if (outcomeRecorded.add(pid)) {
                            completedByProvider[pid] = sections
                            entry.circuitBreaker.recordSuccess()
                        }
                    } catch (_: TimeoutCancellationException) {
                        if (outcomeRecorded.add(pid)) {
                            partialFlag.set(true)
                            val msg = "Timed out after ${effectiveProviderTimeout}ms"
                            warnings += ProviderWarning(pid, "TIMEOUT", msg)
                            entry.circuitBreaker.recordFailure(msg)
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (auth: JellyfinAuthException) {
                        if (outcomeRecorded.add(pid)) {
                            partialFlag.set(true)
                            val redacted = Redactor.redact(auth.message ?: "Authentication required")
                            warnings += ProviderWarning(pid, CircuitBreaker.STATUS_NEEDS_AUTH, redacted)
                            entry.circuitBreaker.recordAuthFailure(redacted)
                        }
                    } catch (t: Throwable) {
                        if (outcomeRecorded.add(pid)) {
                            partialFlag.set(true)
                            val redacted = Redactor.redact(t.message ?: t::class.simpleName ?: "Provider error")
                            warnings += ProviderWarning(pid, "ERROR", redacted)
                            entry.circuitBreaker.recordFailure(t)
                        }
                    }
                }
            }

            val completedAll = withContext(Dispatchers.IO) {
                withTimeoutOrNull(effectiveDeadline) {
                    jobs.forEach { (_, job) -> job.join() }
                    true
                }
            }
            if (completedAll == null) {
                partialFlag.set(true)
                for ((pid, job) in jobs) {
                    job.cancel()
                    if (!completedByProvider.containsKey(pid) && outcomeRecorded.add(pid)) {
                        val msg = "Exceeded ${effectiveDeadline}ms home deadline"
                        warnings += ProviderWarning(pid, "TIMEOUT", msg)
                        managedProviders[pid]?.circuitBreaker?.recordFailure(msg)
                    }
                }
            }
        } finally {
            cancelHandle?.dispose()
            homeScope.cancel()
        }

        // Preserve deterministic provider order: PERSONAL_LIBRARY first, then OPEN_SOURCE, then others
        val orderedSections = eligible
            .sortedBy { providerSortRank(it.provider.kind) }
            .flatMap { completedByProvider[it.provider.id].orEmpty() }
            .filter { it.items.isNotEmpty() }

        return HomeCatalogResult(
            sections = orderedSections,
            partialResults = partialFlag.get(),
            warnings = warnings.toList()
        )
    }

    suspend fun search(query: String, page: Int = 1): List<MediaResult> =
        searchWithStatus(query, page).items

    suspend fun searchWithStatus(query: String, page: Int = 1): ProviderSearchResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return ProviderSearchResult(items = emptyList())
        val safePage = page.coerceAtLeast(1)

        val active = managedProviders.values.filter { entry ->
            entry.enabled &&
                entry.provider is CatalogProvider &&
                ProviderCapability.SEARCH in entry.provider.capabilitySet
        }
        if (active.isEmpty()) return ProviderSearchResult(items = emptyList())

        val warnings = CopyOnWriteArrayList<ProviderWarning>()
        val partialFlag = AtomicBoolean(false)
        val completedByProvider = ConcurrentHashMap<String, List<Pair<ProviderKind, MediaResult>>>()
        val outcomeRecorded = ConcurrentHashMap.newKeySet<String>()
        val overallSearchBudget = (providerTimeoutMs + 250L).coerceAtLeast(100L)

        val searchScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) searchScope.cancel()
        }
        try {
            val jobs = active.map { entry ->
                val pid = entry.provider.id
                val catalog = entry.provider as CatalogProvider
                pid to searchScope.launch {
                    try {
                        val list = entry.circuitBreaker.execute {
                            withContext(entry.dispatcher) {
                                withTimeout(providerTimeoutMs) {
                                    catalog.search(trimmed, safePage)
                                }
                            }
                        }
                        if (outcomeRecorded.add(pid)) {
                            completedByProvider[pid] = list.map { result -> catalog.kind to result }
                        }
                    } catch (coe: CircuitOpenException) {
                        if (outcomeRecorded.add(pid)) {
                            partialFlag.set(true)
                            warnings += ProviderWarning(pid, CircuitBreaker.STATUS_CIRCUIT_OPEN, coe.message ?: "Circuit open")
                        }
                    } catch (_: TimeoutCancellationException) {
                        if (outcomeRecorded.add(pid)) {
                            partialFlag.set(true)
                            // Note: CircuitBreaker.execute already recorded failure on TimeoutCancellationException
                            warnings += ProviderWarning(pid, "TIMEOUT", "Timed out after ${providerTimeoutMs}ms")
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (auth: JellyfinAuthException) {
                        if (outcomeRecorded.add(pid)) {
                            partialFlag.set(true)
                            val redacted = Redactor.redact(auth.message ?: "Authentication required")
                            warnings += ProviderWarning(pid, CircuitBreaker.STATUS_NEEDS_AUTH, redacted)
                            entry.circuitBreaker.recordAuthFailure(redacted)
                        }
                    } catch (t: Throwable) {
                        if (outcomeRecorded.add(pid)) {
                            partialFlag.set(true)
                            val redacted = Redactor.redact(t.message ?: t::class.simpleName ?: "Search failed")
                            warnings += ProviderWarning(pid, "ERROR", redacted)
                        }
                    }
                }
            }

            val completedAll = withContext(Dispatchers.IO) {
                withTimeoutOrNull(overallSearchBudget) {
                    jobs.forEach { (_, job) -> job.join() }
                    true
                }
            }
            if (completedAll == null) {
                partialFlag.set(true)
                for ((pid, job) in jobs) {
                    job.cancel()
                    if (!completedByProvider.containsKey(pid) && outcomeRecorded.add(pid)) {
                        val msg = "Timed out after ${providerTimeoutMs}ms"
                        warnings += ProviderWarning(pid, "TIMEOUT", msg)
                        managedProviders[pid]?.circuitBreaker?.recordFailure(msg)
                    }
                }
            }
        } finally {
            cancelHandle?.dispose()
            searchScope.cancel()
        }

        val perProviderResults = active.flatMap { entry ->
            completedByProvider[entry.provider.id].orEmpty()
        }

        val deduped = deduplicateSearchResults(perProviderResults)
        // Conservative hasMore heuristic: if any provider returned a substantial page (e.g. >= 10), allow next page
        val hasMore = perProviderResults
            .groupBy { (_, item) -> item.providerId }
            .values
            .any { it.size >= 10 }

        return ProviderSearchResult(
            items = deduped,
            hasMore = hasMore,
            partialResults = partialFlag.get(),
            warnings = warnings.toList(),
            rawItems = perProviderResults.sortedBy { (kind, _) -> providerSortRank(kind) }.map { it.second }
        )
    }

    suspend fun loadDetails(canonicalId: String): MediaDetails {
        val (providerId, mediaId) = CanonicalId.parse(canonicalId)
            ?: throw IllegalArgumentException("Invalid canonicalId '$canonicalId'; expected '{providerId}:{mediaId}'")
        return loadDetails(providerId, mediaId)
    }

    suspend fun loadDetails(providerId: String, mediaId: String): MediaDetails {
        val entry = requireActiveProvider(providerId)
        val catalog = entry.provider as? CatalogProvider
            ?: throw IllegalStateException("Provider '$providerId' does not support details")
        return entry.circuitBreaker.execute {
            withContext(entry.dispatcher) {
                withTimeout(providerTimeoutMs) {
                    catalog.loadDetails(mediaId)
                }
            }
        }
    }

    suspend fun resolveSources(canonicalId: String, context: PlaybackContext = PlaybackContext()): List<PlaybackSource> {
        val (providerId, mediaId) = CanonicalId.parse(canonicalId)
            ?: throw IllegalArgumentException("Invalid canonicalId '$canonicalId'; expected '{providerId}:{mediaId}'")
        return resolveSources(providerId, mediaId, context)
    }

    suspend fun resolveSources(
        providerId: String,
        mediaId: String,
        context: PlaybackContext = PlaybackContext()
    ): List<PlaybackSource> {
        val entry = requireActiveProvider(providerId)
        val playback = entry.provider as? PlaybackProvider ?: return emptyList()
        if (ProviderCapability.PLAYBACK !in playback.capabilitySet) {
            return emptyList()
        }
        return entry.circuitBreaker.execute {
            withContext(entry.dispatcher) {
                withTimeout(providerTimeoutMs) {
                    playback.resolve(mediaId, context)
                }
            }
        }
    }

    suspend fun resolveRanked(
        canonicalId: String,
        context: PlaybackContext = PlaybackContext()
    ): SourceRankingResult {
        val sources = resolveSources(canonicalId, context)
        return SourceRanker.rank(sources, context)
    }

    suspend fun resolveRanked(
        providerId: String?,
        mediaId: String,
        canonicalId: String?,
        context: PlaybackContext = PlaybackContext()
    ): SourceRankingResult {
        val trimmedProvider = providerId?.trim()?.takeIf { it.isNotBlank() }
        val trimmedMedia = mediaId.trim()
        val resolvedPair = when {
            trimmedProvider != null && trimmedProvider != "tmdb" && trimmedMedia.isNotBlank() -> {
                val strippedMedia = if (trimmedMedia.startsWith("$trimmedProvider:")) {
                    trimmedMedia.removePrefix("$trimmedProvider:")
                } else {
                    trimmedMedia
                }
                trimmedProvider to strippedMedia
            }
            !canonicalId.isNullOrBlank() -> CanonicalId.parse(canonicalId)
            trimmedProvider != null && trimmedMedia.isNotBlank() -> trimmedProvider to trimmedMedia
            else -> CanonicalId.parse(trimmedMedia)
        } ?: throw IllegalArgumentException("Provider ID and media ID are required")

        val (targetProviderId, targetMediaId) = resolvedPair
        val sources = resolveSources(targetProviderId, targetMediaId, context)
        return SourceRanker.rank(sources, context)
    }

    private fun requireActiveProvider(providerId: String): ManagedProvider {
        val entry = managedProviders[providerId]
            ?: throw NoSuchElementException("Unknown provider '$providerId'")
        if (!entry.enabled) {
            throw IllegalStateException("Provider '$providerId' is disabled")
        }
        return entry
    }

    private fun applyJellyfinRecord(record: ProviderRegistryRecord) {
        val payload = runCatching {
            json.decodeFromString<JellyfinConfigPayload>(record.configJson)
        }.getOrNull()

        val validConfig = payload != null &&
            payload.serverUrl.isNotBlank() &&
            payload.apiKey.isNotBlank()

        val host = if (record.enabled && validConfig) {
            runCatching { URI(payload!!.serverUrl.trim()).host }
                .getOrNull()
                ?.let(SsrfValidator::normalizeHost)
                ?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        // Dynamic SSRF allowlist contains ONLY the configured Jellyfin hostname when enabled
        dynamicJellyfinHosts.set(if (host != null) setOf(host) else emptySet())
        onAllowlistedHostsChanged(currentAllowlistedLocalHosts())

        val breaker = getOrCreateBreaker(JellyfinProvider.PROVIDER_ID, record)
        val dispatcher = getOrCreateDispatcher(JellyfinProvider.PROVIDER_ID)

        if (validConfig) {
            configErrors.remove(JellyfinProvider.PROVIDER_ID)
            val adapter = jellyfinFactory(payload!!, record.name, okHttpClient, ssrfValidator)
            managedProviders[JellyfinProvider.PROVIDER_ID] = ManagedProvider(
                provider = adapter,
                enabled = record.enabled,
                dispatcher = dispatcher,
                circuitBreaker = breaker
            )
        } else {
            configErrors[JellyfinProvider.PROVIDER_ID] = "Invalid Jellyfin configuration (serverUrl or apiKey missing)"
            managedProviders.remove(JellyfinProvider.PROVIDER_ID)
        }
    }

    private fun applyLiveTvConfig(record: ProviderRegistryRecord?) {
        if (!config.featureFlags.enableLiveTv) {
            managedProviders.remove(LiveTvProvider.PROVIDER_ID)
            configErrors.remove(LiveTvProvider.PROVIDER_ID)
            return
        }

        val resolvedConfig: LiveTvConfig? = if (record != null) {
            val parsed = runCatching {
                json.decodeFromString<LiveTvConfig>(record.configJson)
            }.getOrNull()
            if (parsed == null || parsed.playlistUrl.isBlank()) {
                configErrors[LiveTvProvider.PROVIDER_ID] = "Invalid Live TV configuration (playlistUrl missing)"
                managedProviders.remove(LiveTvProvider.PROVIDER_ID)
                getOrCreateBreaker(LiveTvProvider.PROVIDER_ID, record)
                return
            }
            parsed.copy(
                playlistUrl = parsed.playlistUrl.trim(),
                name = parsed.name.ifBlank { record.name.ifBlank { "Live TV" } }
            )
        } else {
            config.liveTvPlaylistUrl?.trim()?.takeIf { it.isNotBlank() }?.let { url ->
                LiveTvConfig(
                    playlistUrl = url,
                    name = config.liveTvPlaylistName.ifBlank { "Live TV" }
                )
            }
        }

        if (resolvedConfig == null) {
            configErrors.remove(LiveTvProvider.PROVIDER_ID)
            managedProviders.remove(LiveTvProvider.PROVIDER_ID)
            return
        }

        val breaker = getOrCreateBreaker(LiveTvProvider.PROVIDER_ID, record)
        val dispatcher = getOrCreateDispatcher(LiveTvProvider.PROVIDER_ID)
        val ssrfFailure = runCatching { ssrfValidator.validate(resolvedConfig.playlistUrl) }.exceptionOrNull()
        if (ssrfFailure != null) {
            configErrors[LiveTvProvider.PROVIDER_ID] = Redactor.redact(
                ssrfFailure.message ?: "Live TV playlist URL rejected by SsrfValidator"
            )
            managedProviders.remove(LiveTvProvider.PROVIDER_ID)
            return
        }

        configErrors.remove(LiveTvProvider.PROVIDER_ID)
        val adapter = liveTvFactory({ resolvedConfig }, okHttpClient, ssrfValidator)
        (adapter as? LiveTvProvider)?.invalidateCache()
        managedProviders[LiveTvProvider.PROVIDER_ID] = ManagedProvider(
            provider = adapter,
            enabled = record?.enabled ?: true,
            dispatcher = dispatcher,
            circuitBreaker = breaker
        )
    }

    private fun getOrCreateDispatcher(providerId: String): CoroutineDispatcher {
        return dispatchers.computeIfAbsent(providerId) {
            Dispatchers.IO.limitedParallelism(perProviderParallelism.coerceAtLeast(1))
        }
    }

    private fun getOrCreateBreaker(providerId: String, record: ProviderRegistryRecord?): CircuitBreaker {
        return circuitBreakers.computeIfAbsent(providerId) {
            CircuitBreaker(
                providerId = providerId,
                failureThreshold = failureThreshold,
                openDurationMs = openDurationMs,
                clock = clock,
                repository = repositories.providers
            ).also { breaker ->
                if (record != null) {
                    breaker.restoreFromRegistry(
                        healthStatus = record.healthStatus,
                        failureCount = record.failureCount,
                        lastError = record.lastError,
                        updatedAtMs = record.updatedAt
                    )
                }
            }
        }
    }

    private fun providerSortRank(kind: ProviderKind): Int = when (kind) {
        ProviderKind.PERSONAL_LIBRARY -> 0
        ProviderKind.OPEN_SOURCE -> 1
        ProviderKind.OFFICIAL_API -> 2
        ProviderKind.STREMIO_ADDON -> 3
        ProviderKind.CLOUDSTREAM_COMPAT -> 4
    }

    private fun deduplicateSearchResults(items: List<Pair<ProviderKind, MediaResult>>): List<MediaResult> {
        // Prioritize PERSONAL_LIBRARY so personal library items win (title, year) collisions
        val prioritized = items.sortedBy { (kind, _) -> providerSortRank(kind) }

        val seenCanonicalIds = HashSet<String>()
        val seenTitleYear = HashSet<String>()
        val output = mutableListOf<MediaResult>()

        for ((_, result) in prioritized) {
            if (!seenCanonicalIds.add(result.canonicalId)) continue
            if (result.year != null) {
                val normalizedTitle = result.title.trim().lowercase().replace(WHITESPACE_REGEX, " ")
                val key = "$normalizedTitle|${result.year}"
                if (!seenTitleYear.add(key)) continue
            }
            output += result
        }
        return output
    }

    companion object {
        const val DEFAULT_PARALLELISM = 4
        const val DEFAULT_PROVIDER_TIMEOUT_MS = 6_000L
        const val DEFAULT_HOME_PROVIDER_TIMEOUT_MS = 2_500L
        const val DEFAULT_HOME_DEADLINE_MS = 2_500L
        const val MAX_HOME_CATEGORIES_PER_PROVIDER = 3
        private val WHITESPACE_REGEX = Regex("""\s+""")

        fun defaultProviderOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        fun defaultOkHttpClient(): OkHttpClient = defaultProviderOkHttpClient()
    }
}
