package com.lagradost.cloudstream.tizen

import android.content.Context
import com.googlecode.d2j.dex.Dex2jar
import com.lagradost.cloudstream.tizen.providers.ProviderManager
import com.lagradost.cloudstream.tizen.security.SsrfValidator
import com.lagradost.cloudstream.tizen.security.readBytesCancellable
import com.lagradost.cloudstream.tizen.security.readTextCancellable
import com.lagradost.cloudstream.tizen.worker.PluginWorkerClient
import com.lagradost.cloudstream.tizen.worker.WorkerResponse
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.net.URLClassLoader
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

@Serializable
data class StoredRepo(
    val url: String,
    val name: String,
    val description: String? = null,
    val iconUrl: String? = null,
    val pluginLists: List<String> = emptyList()
)

@Serializable
private data class RemoteRepoJson(
    val name: String = "Unknown Repo",
    val description: String? = null,
    val iconUrl: String? = null,
    val manifestVersion: Int = 1,
    val pluginLists: List<String> = emptyList()
)

@Serializable
private data class RemoteSitePluginJson(
    val url: String,
    val jarUrl: String? = null,
    val status: Int = 1,
    val version: Int = 1,
    val apiVersion: Int = 1,
    val name: String,
    val internalName: String,
    val authors: List<String> = emptyList(),
    val description: String? = null,
    val repositoryUrl: String? = null,
    val tvTypes: List<String>? = null,
    val language: String? = null,
    val iconUrl: String? = null,
    val fileSize: Long? = null,
    val fileHash: String? = null
)

object TizenPluginManager {
    data class WorkerConfig(
        val enabled: Boolean = true,
        val maxHeapMb: Int = 128,
        val callTimeoutMs: Long = 5_000L,
        val fallbackInProcessOnWorkerFailure: Boolean = true
    ) {
        companion object {
            private fun parseBooleanEnv(raw: String?, default: Boolean): Boolean {
                val norm = raw?.trim()?.lowercase() ?: return default
                return when (norm) {
                    "true", "1", "yes", "on" -> true
                    "false", "0", "no", "off" -> false
                    else -> default
                }
            }

            fun fromEnv(env: Map<String, String> = System.getenv()): WorkerConfig {
                val enabled = parseBooleanEnv(env["TIZEN_FF_PLUGIN_WORKER"], true)
                val maxHeapMb = env["TIZEN_PLUGIN_WORKER_MAX_HEAP_MB"]?.trim()?.toIntOrNull()?.coerceIn(32, 1024) ?: 128
                val callTimeoutMs = env["TIZEN_PLUGIN_WORKER_TIMEOUT_MS"]?.trim()?.toLongOrNull()?.coerceIn(100L, 60_000L) ?: 5_000L
                val fallback = parseBooleanEnv(env["TIZEN_PLUGIN_WORKER_FALLBACK"], true)
                return WorkerConfig(
                    enabled = enabled,
                    maxHeapMb = maxHeapMb,
                    callTimeoutMs = callTimeoutMs,
                    fallbackInProcessOnWorkerFailure = fallback
                )
            }
        }
    }

    data class WorkerStatus(
        val enabled: Boolean,
        val alive: Boolean,
        val maxHeapMb: Int,
        val callTimeoutMs: Long,
        val fallbackInProcessOnWorkerFailure: Boolean,
        val startCount: Int = 0,
        val lastError: String? = null
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mutex = Mutex()
    private val loadLock = Any()
    private val workerLock = Any()

    @Volatile
    private var activeDataDir: File? = null

    @Volatile
    private var workerConfig: WorkerConfig = WorkerConfig.fromEnv()

    @Volatile
    private var workerClient: PluginWorkerClient? = null

    @Volatile
    private var workerClientFactory: (WorkerConfig) -> PluginWorkerClient = { cfg ->
        PluginWorkerClient(maxHeapMb = cfg.maxHeapMb, callTimeoutMs = cfg.callTimeoutMs)
    }

    @Volatile
    private var shutdownHookRegistered: Boolean = false

    @Volatile
    private var lastWorkerError: String? = null

    private val loadedPlugins = ConcurrentHashMap<String, BasePlugin>()
    private val loadedTimestamps = ConcurrentHashMap<String, Long>()
    private val classLoaders = ConcurrentHashMap<String, URLClassLoader>()

    fun currentWorkerConfig(): WorkerConfig = workerConfig

    fun configureWorker(config: WorkerConfig) {
        synchronized(workerLock) {
            val restartNeeded = workerConfig.enabled != config.enabled ||
                workerConfig.maxHeapMb != config.maxHeapMb ||
                workerConfig.callTimeoutMs != config.callTimeoutMs
            workerConfig = config
            if (restartNeeded || !config.enabled) {
                workerClient?.let { runCatching { it.close() } }
                workerClient = null
            }
        }
    }

    fun configureWorker(
        enabled: Boolean = workerConfig.enabled,
        maxHeapMb: Int = workerConfig.maxHeapMb,
        callTimeoutMs: Long = workerConfig.callTimeoutMs,
        fallbackInProcessOnWorkerFailure: Boolean = workerConfig.fallbackInProcessOnWorkerFailure
    ) {
        configureWorker(
            WorkerConfig(
                enabled = enabled,
                maxHeapMb = maxHeapMb,
                callTimeoutMs = callTimeoutMs,
                fallbackInProcessOnWorkerFailure = fallbackInProcessOnWorkerFailure
            )
        )
    }

    fun resetWorkerConfigForTests() {
        synchronized(workerLock) {
            workerClient?.let { runCatching { it.close() } }
            workerClient = null
            workerClientFactory = { cfg ->
                PluginWorkerClient(maxHeapMb = cfg.maxHeapMb, callTimeoutMs = cfg.callTimeoutMs)
            }
            workerConfig = WorkerConfig.fromEnv()
            lastWorkerError = null
        }
    }

    internal fun setWorkerClientFactoryForTests(factory: ((WorkerConfig) -> PluginWorkerClient)?) {
        synchronized(workerLock) {
            workerClient?.let { runCatching { it.close() } }
            workerClient = null
            workerClientFactory = factory ?: { cfg ->
                PluginWorkerClient(maxHeapMb = cfg.maxHeapMb, callTimeoutMs = cfg.callTimeoutMs)
            }
        }
    }

    internal fun killWorkerProcessForTests() {
        synchronized(workerLock) {
            workerClient?.killProcessForTests()
        }
    }

    fun ensureWorkerStarted(): PluginWorkerClient {
        synchronized(workerLock) {
            val cfg = workerConfig
            check(cfg.enabled) { "PluginWorker is disabled in WorkerConfig" }
            val existing = workerClient
            if (existing != null) {
                if (!existing.isAlive()) {
                    existing.ensureStarted()
                }
                ensureShutdownHookLocked()
                return existing
            }
            val created = workerClientFactory(cfg)
            created.ensureStarted()
            workerClient = created
            ensureShutdownHookLocked()
            return created
        }
    }

    private fun ensureShutdownHookLocked() {
        if (shutdownHookRegistered) return
        runCatching {
            Runtime.getRuntime().addShutdownHook(
                Thread({ runCatching { shutdownWorker() } }, "tizen-plugin-worker-shutdown")
            )
            shutdownHookRegistered = true
        }
    }

    fun workerStatus(): WorkerStatus {
        synchronized(workerLock) {
            val cfg = workerConfig
            val client = workerClient
            return WorkerStatus(
                enabled = cfg.enabled,
                alive = client?.isAlive() == true,
                maxHeapMb = cfg.maxHeapMb,
                callTimeoutMs = cfg.callTimeoutMs,
                fallbackInProcessOnWorkerFailure = cfg.fallbackInProcessOnWorkerFailure,
                startCount = client?.startCount ?: 0,
                lastError = lastWorkerError
            )
        }
    }

    fun shutdownWorker() {
        synchronized(workerLock) {
            workerClient?.let { runCatching { it.close() } }
            workerClient = null
        }
    }

    fun unloadAllForTests() {
        synchronized(loadLock) {
            loadedPlugins.keys.toList().forEach { unloadPluginLocked(it) }
            loadedTimestamps.clear()
            classLoaders.keys.toList().forEach { key ->
                classLoaders.remove(key)?.let { runCatching { it.close() } }
            }
            activeDataDir = null
        }
    }

    private fun resolveDataDir(customDataDir: File?, customPluginsDir: File?): File {
        return customDataDir
            ?: customPluginsDir?.parentFile
            ?: activeDataDir
            ?: File("tizen-server-data")
    }

    private fun resolvePluginsDir(customPluginsDir: File?, dataDir: File): File {
        return customPluginsDir ?: File(dataDir, "plugins")
    }

    private fun convertedDirFor(dataDir: File): File = File(dataDir, "converted").apply { mkdirs() }
    private fun reposFileFor(dataDir: File): File = File(dataDir, "repos.json")

    fun init(customPluginsDir: File? = null, customDataDir: File? = null) {
        val dataDir = resolveDataDir(customDataDir, customPluginsDir)
        activeDataDir = dataDir
        val dir = resolvePluginsDir(customPluginsDir, dataDir)
        if (!dir.exists()) return

        val files = dir.listFiles { file ->
            file.isFile && (file.extension.equals("cs3", true) || file.extension.equals("jar", true))
        }.orEmpty()
        if (files.isEmpty()) return

        files.forEach { file ->
            if (!isAllowlistedPlugin(file)) {
                System.err.println("Skipping non-allowlisted in-process plugin ${file.name}")
                return@forEach
            }
            runCatching { loadPluginFile(file, dataDir) }
                .onFailure { System.err.println("Failed to load plugin ${file.name}: ${it.message}") }
        }
    }

    fun isAllowlistedPlugin(file: File): Boolean {
        if (!file.extension.equals("jar", ignoreCase = true)) return false
        val expectedHash = APPROVED_PLUGIN_HASHES[file.name] ?: return false
        val actualHash = runCatching { sha256(file) }.getOrNull() ?: return false
        return actualHash.equals(expectedHash, ignoreCase = true)
    }

    fun providersForPluginsDir(pluginsDir: File): List<MainAPI> {
        val normalizedDir = runCatching { pluginsDir.canonicalFile }.getOrElse { pluginsDir.absoluteFile }
        val all = APIHolder.allProviders.toList()
        return all.filter { api ->
            val src = api.sourcePlugin ?: return@filter false
            val srcParent = runCatching { File(src).canonicalFile.parentFile }.getOrNull()
            srcParent == normalizedDir
        }
    }

    fun getRepos(dataDir: File? = null): List<StoredRepo> {
        val dir = resolveDataDir(dataDir, null)
        val file = reposFileFor(dir)
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<StoredRepo>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun saveRepos(repos: List<StoredRepo>, dataDir: File) {
        dataDir.mkdirs()
        reposFileFor(dataDir).writeText(json.encodeToString(repos))
    }

    suspend fun addRepo(
        rawUrl: String,
        dataDir: File? = null,
        ssrfValidator: SsrfValidator = SsrfValidator(),
        okHttpClient: OkHttpClient = ProviderManager.defaultProviderOkHttpClient()
    ): StoredRepo = mutex.withLock {
        val dir = resolveDataDir(dataDir, null)
        val url = rawUrl.trim()
        ssrfValidator.validate(url)
        val body = fetchTextWithSsrf(url, ssrfValidator, okHttpClient)
        val parsed = json.decodeFromString<RemoteRepoJson>(body)
        val entry = StoredRepo(
            url = url,
            name = parsed.name,
            description = parsed.description,
            iconUrl = parsed.iconUrl,
            pluginLists = parsed.pluginLists
        )
        val updated = getRepos(dir).filterNot { it.url == url } + entry
        saveRepos(updated, dir)
        entry
    }

    suspend fun removeRepo(url: String, dataDir: File? = null) = mutex.withLock {
        val dir = resolveDataDir(dataDir, null)
        val updated = getRepos(dir).filterNot { it.url == url }
        saveRepos(updated, dir)
    }

    suspend fun listRepoPlugins(
        repoUrl: String,
        dataDir: File? = null,
        ssrfValidator: SsrfValidator = SsrfValidator(),
        okHttpClient: OkHttpClient = ProviderManager.defaultProviderOkHttpClient()
    ): List<RepoPluginDto> {
        val dir = resolveDataDir(dataDir, null)
        val pluginsDir = File(dir, "plugins")
        val trimmedRepoUrl = repoUrl.trim()
        ssrfValidator.validate(trimmedRepoUrl)
        val repo = getRepos(dir).firstOrNull { it.url == trimmedRepoUrl }
            ?: addRepo(trimmedRepoUrl, dir, ssrfValidator, okHttpClient)

        val installedNames = pluginsDir.listFiles()?.map { it.nameWithoutExtension }?.toSet() ?: emptySet()
        val results = mutableListOf<RepoPluginDto>()

        for (listUrl in repo.pluginLists) {
            val text = runCatching { fetchTextWithSsrf(listUrl, ssrfValidator, okHttpClient) }.getOrNull() ?: continue
            val list = runCatching { json.decodeFromString<List<RemoteSitePluginJson>>(text) }.getOrNull() ?: continue
            for (p in list) {
                val safeName = sanitizeName(p.internalName)
                results += RepoPluginDto(
                    name = p.name,
                    internalName = p.internalName,
                    url = p.url,
                    jarUrl = p.jarUrl,
                    repositoryUrl = repo.url,
                    version = p.version,
                    status = p.status,
                    language = p.language,
                    description = p.description,
                    iconUrl = p.iconUrl,
                    tvTypes = p.tvTypes ?: emptyList(),
                    installed = installedNames.contains(safeName)
                )
            }
        }
        return results
    }

    suspend fun installPlugin(
        req: InstallPluginRequest,
        dataDir: File? = null,
        ssrfValidator: SsrfValidator = SsrfValidator(),
        okHttpClient: OkHttpClient = ProviderManager.defaultProviderOkHttpClient()
    ): Boolean {
        val dir = resolveDataDir(dataDir, null)
        val safeName = sanitizeName(req.internalName.trim())
        if (safeName.isBlank()) {
            throw IllegalArgumentException("Plugin internalName is required")
        }
        val downloadUrl = (req.jarUrl?.takeIf { it.isNotBlank() } ?: req.url).trim()
        ssrfValidator.validate(downloadUrl)

        val bytes = fetchBytesWithSsrf(downloadUrl, ssrfValidator, okHttpClient)
        return withContext(Dispatchers.IO) {
            val pluginsDir = File(dir, "plugins").apply { mkdirs() }
            val ext = if (downloadUrl.substringBefore('?').endsWith(".jar", ignoreCase = true)) "jar" else "cs3"
            val targetFile = File(pluginsDir, "$safeName.$ext")
            targetFile.writeBytes(bytes)
            loadPluginFile(targetFile, dir)
            true
        }
    }

    private suspend fun fetchTextWithSsrf(
        url: String,
        ssrfValidator: SsrfValidator,
        okHttpClient: OkHttpClient
    ): String {
        val req = Request.Builder()
            .url(url.trim())
            .header("User-Agent", "CloudStreamTizen/4.1")
            .header("Accept", "application/json, text/plain;q=0.9")
            .get()
            .build()
        return ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Upstream HTTP ${resp.code} fetching $url")
            }
            resp.readTextCancellable()
        }
    }

    private suspend fun fetchBytesWithSsrf(
        url: String,
        ssrfValidator: SsrfValidator,
        okHttpClient: OkHttpClient
    ): ByteArray {
        val req = Request.Builder()
            .url(url.trim())
            .header("User-Agent", "CloudStreamTizen/4.1")
            .get()
            .build()
        return ssrfValidator.executeWithSsrfGuardSuspend(okHttpClient, req).use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Upstream HTTP ${resp.code} downloading plugin")
            }
            resp.readBytesCancellable(MAX_PLUGIN_DOWNLOAD_BYTES)
        }
    }

    private const val MAX_PLUGIN_DOWNLOAD_BYTES = 50 * 1024 * 1024

    private val APPROVED_PLUGIN_HASHES = mapOf(
        "DailymotionProvider.jar" to "542C325F2E1E1F61DB60952D161325B62FF58712B1B2020E6DF50727FDD03BF2",
        "InternetArchiveProvider.jar" to "765F2F7664630C343420019EE86345451F5C950177B0F0319623282BDE9BD58F",
        "InvidiousProvider.jar" to "D38E909BCEBA6C65C47A028A8AADFE83D09DA976FFAEF9CB2DD35A7C227B8453",
        "TwitchProvider.jar" to "88086809ED6CCC21CCA611CE2BA4F2563B1082486FFDA3DAA6350DA9126B548B",
        "YoutubeProvider.jar" to "0D83E79F196464E50B8B1AA4C13683B2428FC3556651A0D190981C1149B3EA41"
    )

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { "%02X".format(it) }
    }

    fun loadPluginFile(file: File, customDataDir: File? = null) {
        require(isAllowlistedPlugin(file)) {
            "Plugin ${file.name} is not in the curated SHA-256 allowlist"
        }
        val canonicalFile = runCatching { file.canonicalFile }.getOrElse { file.absoluteFile }
        val key = canonicalFile.absolutePath
        val lastMod = canonicalFile.lastModified()

        synchronized(loadLock) {
            if (loadedPlugins.containsKey(key) && loadedTimestamps[key] == lastMod) {
                return
            }

            verifyPluginWithWorkerIfEnabled(canonicalFile)

            val dataDir = customDataDir ?: canonicalFile.parentFile?.parentFile ?: resolveDataDir(null, null)
            dataDir.mkdirs()
            unloadPluginLocked(key)

            val (jarFile, manifest) = if (canonicalFile.extension.equals("cs3", ignoreCase = true)) {
                convertCs3ToJar(canonicalFile, dataDir)
            } else {
                val mf = runCatching { readManifestFromZip(canonicalFile) }.getOrNull()
                canonicalFile to mf
            }

            val loader = URLClassLoader(arrayOf(jarFile.toURI().toURL()), this::class.java.classLoader)
            val className = manifest?.pluginClassName ?: findPluginClassName(jarFile, loader)
                ?: run {
                    runCatching { loader.close() }
                    error("Could not find BasePlugin subclass in ${canonicalFile.name}")
                }

            val clazz = loader.loadClass(className)
            val instance = clazz.getDeclaredConstructor().newInstance() as BasePlugin
            instance.filename = key

            if (instance is Plugin) {
                instance.load(Context(dataDir))
            } else {
                instance.load()
            }

            loadedPlugins[key] = instance
            loadedTimestamps[key] = lastMod
            classLoaders[key] = loader
            println("Loaded plugin ${manifest?.name ?: canonicalFile.name} ($className)")
        }
    }

    private fun verifyPluginWithWorkerIfEnabled(canonicalFile: File) {
        val cfg = workerConfig
        if (!cfg.enabled) return

        val expectedHash = APPROVED_PLUGIN_HASHES[canonicalFile.name]
        val verifyResp: WorkerResponse
        val probeResp: WorkerResponse?
        try {
            val worker = ensureWorkerStarted()
            verifyResp = worker.execute("verifyPlugin", canonicalFile.absolutePath, expectedHash)
            probeResp = if (verifyResp.ok && canonicalFile.extension.equals("jar", ignoreCase = true)) {
                worker.execute("probePlugin", canonicalFile.absolutePath, expectedHash)
            } else {
                null
            }
            lastWorkerError = null
        } catch (t: Throwable) {
            val msg = t.message ?: t::class.java.simpleName
            lastWorkerError = msg
            if (!cfg.fallbackInProcessOnWorkerFailure) {
                throw IllegalStateException(
                    "PluginWorker verification failed for ${canonicalFile.name} (fallback disabled): $msg",
                    t
                )
            }
            System.err.println(
                "Warning: PluginWorker verification failed for ${canonicalFile.name} ($msg); falling back to in-process allowlist SHA-256 check"
            )
            require(isAllowlistedPlugin(canonicalFile)) {
                "Plugin ${canonicalFile.name} failed in-process allowlist fallback verification"
            }
            return
        }

        if (!verifyResp.ok) {
            val err = verifyResp.error ?: "UNKNOWN_WORKER_REJECTION"
            lastWorkerError = err
            throw IllegalArgumentException("PluginWorker rejected ${canonicalFile.name}: $err")
        }
        if (probeResp != null && !probeResp.ok) {
            val err = probeResp.error ?: "UNKNOWN_PROBE_REJECTION"
            lastWorkerError = err
            throw IllegalArgumentException("PluginWorker probe rejected ${canonicalFile.name}: $err")
        }
    }

    private fun unloadPluginLocked(key: String) {
        loadedPlugins.remove(key)?.let { plugin ->
            runCatching { plugin.beforeUnload() }
        }
        loadedTimestamps.remove(key)
        classLoaders.remove(key)?.let { loader ->
            runCatching { loader.close() }
        }
        APIHolder.allProviders.filter { it.sourcePlugin == key }.forEach {
            APIHolder.allProviders.remove(it)
            APIHolder.removePluginMapping(it)
        }
    }

    private fun findPluginClassName(jarFile: File, loader: URLClassLoader): String? {
        ZipFile(jarFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (!entry.isDirectory && name.endsWith(".class") && !name.contains("$")) {
                    val fqcn = name.removeSuffix(".class").replace('/', '.')
                    val cls = runCatching { loader.loadClass(fqcn) }.getOrNull() ?: continue
                    if (BasePlugin::class.java.isAssignableFrom(cls) &&
                        !java.lang.reflect.Modifier.isAbstract(cls.modifiers)
                    ) {
                        return fqcn
                    }
                }
            }
        }
        return null
    }

    private fun readManifestFromZip(zipFile: File): BasePlugin.Manifest {
        ZipFile(zipFile).use { zip ->
            val entry = zip.getEntry("manifest.json")
                ?: error("No manifest.json in ${zipFile.name}")
            val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
            return json.decodeFromString<BasePlugin.Manifest>(text)
        }
    }

    private fun convertCs3ToJar(cs3File: File, dataDir: File): Pair<File, BasePlugin.Manifest> {
        val manifest = readManifestFromZip(cs3File)
        val convertedDir = convertedDirFor(dataDir)
        val outJar = File(convertedDir, "${cs3File.nameWithoutExtension}.jar")

        // Reconvert only if cs3 is newer than cached jar
        if (!outJar.exists() || cs3File.lastModified() > outJar.lastModified()) {
            val tempDex = File(convertedDir, "${cs3File.nameWithoutExtension}.dex")
            ZipFile(cs3File).use { zip ->
                val dexEntry = zip.getEntry("classes.dex")
                    ?: error("No classes.dex in ${cs3File.name}")
                zip.getInputStream(dexEntry).use { input ->
                    tempDex.outputStream().use { output -> input.copyTo(output) }
                }
            }
            Dex2jar.from(tempDex)
                .skipDebug(true)
                .to(outJar.toPath())
            tempDex.delete()
        }

        return outJar to manifest
    }

    private fun sanitizeName(name: String): String {
        return name.replace(Regex("[^A-Za-z0-9._-]"), "_")
    }
}
