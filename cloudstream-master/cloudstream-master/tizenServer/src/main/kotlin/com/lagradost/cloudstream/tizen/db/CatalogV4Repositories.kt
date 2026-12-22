package com.lagradost.cloudstream.tizen.db

import java.sql.Types

data class MediaItemRecord(
    val canonicalId: String,
    val mediaType: String,
    val tmdbId: Int?,
    val imdbId: String?,
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val runtimeMs: Long?,
    val seasonCount: Int?,
    val episodeCount: Int?,
    val certification: String?,
    val metadataJson: String?,
    val metadataProvider: String,
    val updatedAt: Long
)

data class ProviderItemMapRecord(
    val providerId: String,
    val providerItemId: String,
    val canonicalId: String,
    val mediaType: String,
    val matchMethod: String,
    val matchConfidence: Double,
    val lastVerifiedAt: Long
)

data class AvailabilityOfferRecord(
    val id: String,
    val canonicalId: String,
    val providerId: String,
    val regionCode: String,
    val offerType: String,
    val serviceName: String,
    val serviceLogoUrl: String?,
    val deeplinkUrl: String?,
    val webUrl: String?,
    val priceAmount: Double?,
    val currency: String?,
    val qualityLabel: String?,
    val checkedAt: Long,
    val expiresAt: Long,
    val sourceAttribution: String,
    val rawStatus: String
)

data class MediaAssetRecord(
    val id: String,
    val providerId: String,
    val providerItemId: String,
    val canonicalId: String,
    val assetType: String,
    val title: String?,
    val container: String?,
    val videoCodec: String?,
    val audioCodec: String?,
    val width: Int?,
    val height: Int?,
    val bitrateBps: Long?,
    val durationMs: Long?,
    val drmType: String,
    val authorizationMode: String,
    val provenance: String,
    val externalUrl: String?,
    val verifiedAt: Long,
    val expiresAt: Long?
)

class MediaItemRepository(
    private val db: DatabaseManager
) {
    fun upsert(item: MediaItemRecord) = db.withTransaction { conn ->
        conn.prepareStatement(
            """
            INSERT INTO media_items (
                canonical_id, media_type, tmdb_id, imdb_id, title, original_title,
                year, overview, poster_path, backdrop_path, runtime_ms,
                season_count, episode_count, certification, metadata_json,
                metadata_provider, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(canonical_id) DO UPDATE SET
                media_type = excluded.media_type,
                tmdb_id = COALESCE(excluded.tmdb_id, media_items.tmdb_id),
                imdb_id = COALESCE(excluded.imdb_id, media_items.imdb_id),
                title = excluded.title,
                original_title = COALESCE(excluded.original_title, media_items.original_title),
                year = COALESCE(excluded.year, media_items.year),
                overview = COALESCE(excluded.overview, media_items.overview),
                poster_path = COALESCE(excluded.poster_path, media_items.poster_path),
                backdrop_path = COALESCE(excluded.backdrop_path, media_items.backdrop_path),
                runtime_ms = COALESCE(excluded.runtime_ms, media_items.runtime_ms),
                season_count = COALESCE(excluded.season_count, media_items.season_count),
                episode_count = COALESCE(excluded.episode_count, media_items.episode_count),
                certification = COALESCE(excluded.certification, media_items.certification),
                metadata_json = COALESCE(excluded.metadata_json, media_items.metadata_json),
                metadata_provider = excluded.metadata_provider,
                updated_at = excluded.updated_at
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, item.canonicalId)
            ps.setString(2, item.mediaType)
            if (item.tmdbId != null) ps.setInt(3, item.tmdbId) else ps.setNull(3, Types.INTEGER)
            ps.setString(4, item.imdbId)
            ps.setString(5, item.title)
            ps.setString(6, item.originalTitle)
            if (item.year != null) ps.setInt(7, item.year) else ps.setNull(7, Types.INTEGER)
            ps.setString(8, item.overview)
            ps.setString(9, item.posterPath)
            ps.setString(10, item.backdropPath)
            if (item.runtimeMs != null) ps.setLong(11, item.runtimeMs) else ps.setNull(11, Types.INTEGER)
            if (item.seasonCount != null) ps.setInt(12, item.seasonCount) else ps.setNull(12, Types.INTEGER)
            if (item.episodeCount != null) ps.setInt(13, item.episodeCount) else ps.setNull(13, Types.INTEGER)
            ps.setString(14, item.certification)
            ps.setString(15, item.metadataJson)
            ps.setString(16, item.metadataProvider)
            ps.setLong(17, item.updatedAt)
            ps.executeUpdate()
        }
    }

    fun findByCanonicalId(canonicalId: String): MediaItemRecord? = db.withConnection { conn ->
        conn.prepareStatement(
            "SELECT * FROM media_items WHERE canonical_id = ?"
        ).use { ps ->
            ps.setString(1, canonicalId)
            ps.executeQuery().use { rs ->
                if (!rs.next()) null else rs.toMediaItemRecord()
            }
        }
    }

    fun findByCanonicalIds(canonicalIds: Collection<String>): Map<String, MediaItemRecord> {
        val unique = canonicalIds.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, MediaItemRecord>()
        db.withConnection { conn ->
            for (chunk in unique.chunked(200)) {
                val placeholders = chunk.joinToString(",") { "?" }
                conn.prepareStatement(
                    "SELECT * FROM media_items WHERE canonical_id IN ($placeholders)"
                ).use { ps ->
                    chunk.forEachIndexed { idx, cid -> ps.setString(idx + 1, cid) }
                    ps.executeQuery().use { rs ->
                        while (rs.next()) {
                            val rec = rs.toMediaItemRecord()
                            result[rec.canonicalId] = rec
                        }
                    }
                }
            }
        }
        return result
    }

    fun findByTmdbId(tmdbId: Int): List<MediaItemRecord> = db.withConnection { conn ->
        conn.prepareStatement(
            "SELECT * FROM media_items WHERE tmdb_id = ? ORDER BY updated_at DESC"
        ).use { ps ->
            ps.setInt(1, tmdbId)
            ps.executeQuery().use { rs ->
                val list = mutableListOf<MediaItemRecord>()
                while (rs.next()) list += rs.toMediaItemRecord()
                list
            }
        }
    }

    private fun java.sql.ResultSet.toMediaItemRecord() = MediaItemRecord(
        canonicalId = getString("canonical_id"),
        mediaType = getString("media_type"),
        tmdbId = getObject("tmdb_id")?.let { (it as Number).toInt() },
        imdbId = getString("imdb_id"),
        title = getString("title"),
        originalTitle = getString("original_title"),
        year = getObject("year")?.let { (it as Number).toInt() },
        overview = getString("overview"),
        posterPath = getString("poster_path"),
        backdropPath = getString("backdrop_path"),
        runtimeMs = getObject("runtime_ms")?.let { (it as Number).toLong() },
        seasonCount = getObject("season_count")?.let { (it as Number).toInt() },
        episodeCount = getObject("episode_count")?.let { (it as Number).toInt() },
        certification = getString("certification"),
        metadataJson = getString("metadata_json"),
        metadataProvider = getString("metadata_provider"),
        updatedAt = getLong("updated_at")
    )
}

class ProviderItemMapRepository(
    private val db: DatabaseManager
) {
    fun upsert(record: ProviderItemMapRecord) = db.withTransaction { conn ->
        conn.prepareStatement(
            """
            INSERT INTO provider_item_map (
                provider_id, provider_item_id, canonical_id, media_type,
                match_method, match_confidence, last_verified_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(provider_id, provider_item_id) DO UPDATE SET
                canonical_id = excluded.canonical_id,
                media_type = excluded.media_type,
                match_method = excluded.match_method,
                match_confidence = excluded.match_confidence,
                last_verified_at = excluded.last_verified_at
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, record.providerId)
            ps.setString(2, record.providerItemId)
            ps.setString(3, record.canonicalId)
            ps.setString(4, record.mediaType)
            ps.setString(5, record.matchMethod)
            ps.setDouble(6, record.matchConfidence)
            ps.setLong(7, record.lastVerifiedAt)
            ps.executeUpdate()
        }
    }

    fun findByCanonicalId(canonicalId: String): List<ProviderItemMapRecord> = db.withConnection { conn ->
        conn.prepareStatement(
            "SELECT * FROM provider_item_map WHERE canonical_id = ? ORDER BY match_confidence DESC"
        ).use { ps ->
            ps.setString(1, canonicalId)
            ps.executeQuery().use { rs ->
                val list = mutableListOf<ProviderItemMapRecord>()
                while (rs.next()) {
                    list += rs.toProviderItemMapRecord()
                }
                list
            }
        }
    }

    fun findByCanonicalIds(canonicalIds: Collection<String>): List<ProviderItemMapRecord> {
        val unique = canonicalIds.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty()) return emptyList()
        val result = mutableListOf<ProviderItemMapRecord>()
        db.withConnection { conn ->
            for (chunk in unique.chunked(200)) {
                val placeholders = chunk.joinToString(",") { "?" }
                conn.prepareStatement(
                    "SELECT * FROM provider_item_map WHERE canonical_id IN ($placeholders) ORDER BY match_confidence DESC"
                ).use { ps ->
                    chunk.forEachIndexed { idx, cid -> ps.setString(idx + 1, cid) }
                    ps.executeQuery().use { rs ->
                        while (rs.next()) result += rs.toProviderItemMapRecord()
                    }
                }
            }
        }
        return result
    }

    fun findByProviderItem(providerId: String, providerItemId: String): ProviderItemMapRecord? =
        db.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM provider_item_map WHERE provider_id = ? AND provider_item_id = ?"
            ).use { ps ->
                ps.setString(1, providerId)
                ps.setString(2, providerItemId)
                ps.executeQuery().use { rs ->
                    if (rs.next()) rs.toProviderItemMapRecord() else null
                }
            }
        }

    fun findSiblingMappings(canonicalId: String, tmdbId: Int? = null): List<ProviderItemMapRecord> =
        db.withConnection { conn ->
            val inferredTmdbId = tmdbId ?: run {
                val parts = canonicalId.split(':')
                if (parts.size == 3 && parts[0] == "tmdb") parts[2].toIntOrNull() else null
            }
            if (inferredTmdbId != null) {
                conn.prepareStatement(
                    """
                    SELECT DISTINCT m.*
                    FROM provider_item_map m
                    LEFT JOIN media_items mi ON m.canonical_id = mi.canonical_id
                    WHERE m.canonical_id = ?
                       OR m.canonical_id = ?
                       OR m.canonical_id = ?
                       OR mi.tmdb_id = ?
                    ORDER BY m.match_confidence DESC
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, canonicalId)
                    ps.setString(2, "tmdb:movie:$inferredTmdbId")
                    ps.setString(3, "tmdb:tv:$inferredTmdbId")
                    ps.setInt(4, inferredTmdbId)
                    ps.executeQuery().use { rs ->
                        val list = mutableListOf<ProviderItemMapRecord>()
                        while (rs.next()) list += rs.toProviderItemMapRecord()
                        list
                    }
                }
            } else {
                conn.prepareStatement(
                    "SELECT * FROM provider_item_map WHERE canonical_id = ? ORDER BY match_confidence DESC"
                ).use { ps ->
                    ps.setString(1, canonicalId)
                    ps.executeQuery().use { rs ->
                        val list = mutableListOf<ProviderItemMapRecord>()
                        while (rs.next()) list += rs.toProviderItemMapRecord()
                        list
                    }
                }
            }
        }

    fun listByProvider(providerId: String, limit: Int = 200): List<ProviderItemMapRecord> =
        db.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM provider_item_map WHERE provider_id = ? ORDER BY last_verified_at DESC LIMIT ?"
            ).use { ps ->
                ps.setString(1, providerId)
                ps.setInt(2, limit.coerceIn(1, 1000))
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<ProviderItemMapRecord>()
                    while (rs.next()) list += rs.toProviderItemMapRecord()
                    list
                }
            }
        }

    private fun java.sql.ResultSet.toProviderItemMapRecord() = ProviderItemMapRecord(
        providerId = getString("provider_id"),
        providerItemId = getString("provider_item_id"),
        canonicalId = getString("canonical_id"),
        mediaType = getString("media_type"),
        matchMethod = getString("match_method"),
        matchConfidence = getDouble("match_confidence"),
        lastVerifiedAt = getLong("last_verified_at")
    )
}

class AvailabilityOfferRepository(
    private val db: DatabaseManager
) {
    fun replaceOffersForTitle(
        canonicalId: String,
        regionCode: String,
        offers: List<AvailabilityOfferRecord>
    ) = db.withTransaction { conn ->
        conn.prepareStatement(
            "DELETE FROM availability_offers WHERE canonical_id = ? AND region_code = ?"
        ).use { ps ->
            ps.setString(1, canonicalId)
            ps.setString(2, regionCode)
            ps.executeUpdate()
        }

        if (offers.isEmpty()) return@withTransaction

        conn.prepareStatement(
            """
            INSERT INTO availability_offers (
                id, canonical_id, provider_id, region_code, offer_type,
                service_name, service_logo_url, deeplink_url, web_url,
                price_amount, currency, quality_label,
                checked_at, expires_at, source_attribution, raw_status
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            for (offer in offers) {
                ps.setString(1, offer.id)
                ps.setString(2, offer.canonicalId)
                ps.setString(3, offer.providerId)
                ps.setString(4, offer.regionCode)
                ps.setString(5, offer.offerType)
                ps.setString(6, offer.serviceName)
                ps.setString(7, offer.serviceLogoUrl)
                ps.setString(8, offer.deeplinkUrl)
                ps.setString(9, offer.webUrl)
                if (offer.priceAmount != null) ps.setDouble(10, offer.priceAmount) else ps.setNull(10, Types.REAL)
                ps.setString(11, offer.currency)
                ps.setString(12, offer.qualityLabel)
                ps.setLong(13, offer.checkedAt)
                ps.setLong(14, offer.expiresAt)
                ps.setString(15, offer.sourceAttribution)
                ps.setString(16, offer.rawStatus)
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun getOffers(canonicalId: String, regionCode: String): List<AvailabilityOfferRecord> =
        db.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM availability_offers WHERE canonical_id = ? AND region_code = ? ORDER BY offer_type ASC, service_name ASC"
            ).use { ps ->
                ps.setString(1, canonicalId)
                ps.setString(2, regionCode)
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<AvailabilityOfferRecord>()
                    while (rs.next()) {
                        list += AvailabilityOfferRecord(
                            id = rs.getString("id"),
                            canonicalId = rs.getString("canonical_id"),
                            providerId = rs.getString("provider_id"),
                            regionCode = rs.getString("region_code"),
                            offerType = rs.getString("offer_type"),
                            serviceName = rs.getString("service_name"),
                            serviceLogoUrl = rs.getString("service_logo_url"),
                            deeplinkUrl = rs.getString("deeplink_url"),
                            webUrl = rs.getString("web_url"),
                            priceAmount = rs.getObject("price_amount")?.let { (it as Number).toDouble() },
                            currency = rs.getString("currency"),
                            qualityLabel = rs.getString("quality_label"),
                            checkedAt = rs.getLong("checked_at"),
                            expiresAt = rs.getLong("expires_at"),
                            sourceAttribution = rs.getString("source_attribution"),
                            rawStatus = rs.getString("raw_status")
                        )
                    }
                    list
                }
            }
        }
}

class MediaAssetRepository(
    private val db: DatabaseManager
) {
    fun replaceAssetsForCanonical(canonicalId: String, assets: List<MediaAssetRecord>) = db.withTransaction { conn ->
        conn.prepareStatement("DELETE FROM media_assets WHERE canonical_id = ?").use { ps ->
            ps.setString(1, canonicalId)
            ps.executeUpdate()
        }
        if (assets.isEmpty()) return@withTransaction
        conn.prepareStatement(
            """
            INSERT INTO media_assets (
                id, provider_id, provider_item_id, canonical_id, asset_type,
                title, container, video_codec, audio_codec, width, height,
                bitrate_bps, duration_ms, drm_type, authorization_mode,
                provenance, external_url, verified_at, expires_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { ps ->
            for (a in assets) {
                ps.setString(1, a.id)
                ps.setString(2, a.providerId)
                ps.setString(3, a.providerItemId)
                ps.setString(4, a.canonicalId)
                ps.setString(5, a.assetType)
                ps.setString(6, a.title)
                ps.setString(7, a.container)
                ps.setString(8, a.videoCodec)
                ps.setString(9, a.audioCodec)
                if (a.width != null) ps.setInt(10, a.width) else ps.setNull(10, Types.INTEGER)
                if (a.height != null) ps.setInt(11, a.height) else ps.setNull(11, Types.INTEGER)
                if (a.bitrateBps != null) ps.setLong(12, a.bitrateBps) else ps.setNull(12, Types.INTEGER)
                if (a.durationMs != null) ps.setLong(13, a.durationMs) else ps.setNull(13, Types.INTEGER)
                ps.setString(14, a.drmType)
                ps.setString(15, a.authorizationMode)
                ps.setString(16, a.provenance)
                ps.setString(17, a.externalUrl)
                ps.setLong(18, a.verifiedAt)
                if (a.expiresAt != null) ps.setLong(19, a.expiresAt) else ps.setNull(19, Types.INTEGER)
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun getAssetsForCanonical(canonicalId: String): List<MediaAssetRecord> = db.withConnection { conn ->
        conn.prepareStatement("SELECT * FROM media_assets WHERE canonical_id = ?").use { ps ->
            ps.setString(1, canonicalId)
            ps.executeQuery().use { rs ->
                val list = mutableListOf<MediaAssetRecord>()
                while (rs.next()) {
                    list += MediaAssetRecord(
                        id = rs.getString("id"),
                        providerId = rs.getString("provider_id"),
                        providerItemId = rs.getString("provider_item_id"),
                        canonicalId = rs.getString("canonical_id"),
                        assetType = rs.getString("asset_type"),
                        title = rs.getString("title"),
                        container = rs.getString("container"),
                        videoCodec = rs.getString("video_codec"),
                        audioCodec = rs.getString("audio_codec"),
                        width = rs.getObject("width")?.let { (it as Number).toInt() },
                        height = rs.getObject("height")?.let { (it as Number).toInt() },
                        bitrateBps = rs.getObject("bitrate_bps")?.let { (it as Number).toLong() },
                        durationMs = rs.getObject("duration_ms")?.let { (it as Number).toLong() },
                        drmType = rs.getString("drm_type"),
                        authorizationMode = rs.getString("authorization_mode"),
                        provenance = rs.getString("provenance"),
                        externalUrl = rs.getString("external_url"),
                        verifiedAt = rs.getLong("verified_at"),
                        expiresAt = rs.getObject("expires_at")?.let { (it as Number).toLong() }
                    )
                }
                list
            }
        }
    }
}
