package com.lagradost.cloudstream.tizen.db

import com.lagradost.cloudstream.tizen.security.CryptoService
import java.sql.Connection

object Migrations {
    const val LATEST_VERSION = 2

    fun migrate(
        conn: Connection,
        crypto: CryptoService,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        DatabaseManager.configureConnection(conn, enableWal = false)

        conn.createStatement().use { st ->
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS schema_migrations (
                    version INTEGER PRIMARY KEY,
                    applied_at INTEGER NOT NULL
                );
                """.trimIndent()
            )
        }

        val currentVersion = conn.createStatement().use { st ->
            st.executeQuery("SELECT COALESCE(MAX(version), 0) FROM schema_migrations").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }

        if (currentVersion < 1) {
            applyV1(conn, crypto, nowMs)
        }
        if (currentVersion < 2) {
            applyV2(conn, nowMs)
        }

        return conn.createStatement().use { st ->
            st.executeQuery("SELECT COALESCE(MAX(version), 0) FROM schema_migrations").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }

    private fun applyV1(conn: Connection, crypto: CryptoService, nowMs: Long) {
        conn.createStatement().use { st ->
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS profiles (
                    id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    avatar_url TEXT,
                    is_kids INTEGER NOT NULL DEFAULT 0,
                    preferred_lang TEXT NOT NULL DEFAULT 'en',
                    subtitle_lang TEXT DEFAULT 'en',
                    subtitle_style TEXT,
                    created_at INTEGER NOT NULL
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS provider_registry (
                    id TEXT PRIMARY KEY,
                    adapter_type TEXT NOT NULL,
                    name TEXT NOT NULL,
                    config_json TEXT NOT NULL,
                    enabled INTEGER NOT NULL DEFAULT 0,
                    sha256 TEXT,
                    health_status TEXT NOT NULL DEFAULT 'HEALTHY',
                    failure_count INTEGER NOT NULL DEFAULT 0,
                    last_error TEXT,
                    updated_at INTEGER NOT NULL
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS watch_history (
                    id TEXT PRIMARY KEY,
                    profile_id TEXT NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
                    canonical_id TEXT NOT NULL,
                    provider_id TEXT NOT NULL,
                    media_id TEXT NOT NULL,
                    episode_id TEXT,
                    item_key TEXT NOT NULL,
                    title TEXT NOT NULL,
                    poster_url TEXT,
                    position_ms INTEGER NOT NULL DEFAULT 0,
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    completed INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    UNIQUE(profile_id, canonical_id, item_key)
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS watchlist (
                    profile_id TEXT NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
                    canonical_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    media_type TEXT NOT NULL,
                    poster_url TEXT,
                    added_at INTEGER NOT NULL,
                    PRIMARY KEY (profile_id, canonical_id)
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS playback_sessions (
                    id TEXT PRIMARY KEY,
                    token_hash TEXT NOT NULL UNIQUE,
                    device_id TEXT,
                    source_json TEXT NOT NULL,
                    expires_at INTEGER NOT NULL,
                    created_at INTEGER NOT NULL
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS telemetry_logs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    device_id TEXT,
                    level TEXT NOT NULL,
                    component TEXT NOT NULL,
                    message TEXT NOT NULL,
                    context_json TEXT,
                    created_at INTEGER NOT NULL
                );
                """.trimIndent()
            )

            st.execute("CREATE INDEX IF NOT EXISTS idx_watch_history_profile_updated ON watch_history(profile_id, updated_at DESC);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_watchlist_profile_added ON watchlist(profile_id, added_at DESC);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_playback_sessions_expires ON playback_sessions(expires_at);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_telemetry_logs_created ON telemetry_logs(created_at DESC);")
        }

        // Seed default zero-login Family profile
        conn.prepareStatement(
            """
            INSERT OR IGNORE INTO profiles (id, name, avatar_url, is_kids, preferred_lang, subtitle_lang, subtitle_style, created_at)
            VALUES (?, ?, NULL, 0, 'en', 'en', NULL, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, "default")
            ps.setString(2, "Family")
            ps.setLong(3, nowMs)
            ps.executeUpdate()
        }

        // Seed default OpenSources provider
        val encryptedEmptyConfig = crypto.encrypt("{}")
        conn.prepareStatement(
            """
            INSERT OR IGNORE INTO provider_registry (id, adapter_type, name, config_json, enabled, sha256, health_status, failure_count, last_error, updated_at)
            VALUES (?, ?, ?, ?, 1, NULL, 'HEALTHY', 0, NULL, ?)
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, "opensources")
            ps.setString(2, "open")
            ps.setString(3, "OpenSources")
            ps.setString(4, encryptedEmptyConfig)
            ps.setLong(5, nowMs)
            ps.executeUpdate()
        }

        conn.prepareStatement(
            "INSERT OR IGNORE INTO schema_migrations (version, applied_at) VALUES (1, ?)"
        ).use { ps ->
            ps.setLong(1, nowMs)
            ps.executeUpdate()
        }
    }

    private fun applyV2(conn: Connection, nowMs: Long) {
        conn.createStatement().use { st ->
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS media_items (
                    canonical_id TEXT PRIMARY KEY,
                    media_type TEXT NOT NULL,
                    tmdb_id INTEGER,
                    imdb_id TEXT,
                    title TEXT NOT NULL,
                    original_title TEXT,
                    year INTEGER,
                    overview TEXT,
                    poster_path TEXT,
                    backdrop_path TEXT,
                    runtime_ms INTEGER,
                    season_count INTEGER,
                    episode_count INTEGER,
                    certification TEXT,
                    metadata_json TEXT,
                    metadata_provider TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS provider_item_map (
                    provider_id TEXT NOT NULL,
                    provider_item_id TEXT NOT NULL,
                    canonical_id TEXT NOT NULL,
                    media_type TEXT NOT NULL,
                    match_method TEXT NOT NULL,
                    match_confidence REAL NOT NULL,
                    last_verified_at INTEGER NOT NULL,
                    PRIMARY KEY (provider_id, provider_item_id)
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS availability_offers (
                    id TEXT PRIMARY KEY,
                    canonical_id TEXT NOT NULL,
                    provider_id TEXT NOT NULL,
                    region_code TEXT NOT NULL,
                    offer_type TEXT NOT NULL,
                    service_name TEXT NOT NULL,
                    service_logo_url TEXT,
                    deeplink_url TEXT,
                    web_url TEXT,
                    price_amount REAL,
                    currency TEXT,
                    quality_label TEXT,
                    checked_at INTEGER NOT NULL,
                    expires_at INTEGER NOT NULL,
                    source_attribution TEXT NOT NULL,
                    raw_status TEXT NOT NULL
                );
                """.trimIndent()
            )

            st.execute(
                """
                CREATE TABLE IF NOT EXISTS media_assets (
                    id TEXT PRIMARY KEY,
                    provider_id TEXT NOT NULL,
                    provider_item_id TEXT NOT NULL,
                    canonical_id TEXT NOT NULL,
                    asset_type TEXT NOT NULL,
                    title TEXT,
                    container TEXT,
                    video_codec TEXT,
                    audio_codec TEXT,
                    width INTEGER,
                    height INTEGER,
                    bitrate_bps INTEGER,
                    duration_ms INTEGER,
                    drm_type TEXT NOT NULL,
                    authorization_mode TEXT NOT NULL,
                    provenance TEXT NOT NULL,
                    external_url TEXT,
                    verified_at INTEGER NOT NULL,
                    expires_at INTEGER
                );
                """.trimIndent()
            )

            st.execute("CREATE INDEX IF NOT EXISTS idx_media_items_tmdb ON media_items(tmdb_id);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_media_items_title ON media_items(title);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_provider_item_map_canonical ON provider_item_map(canonical_id);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_availability_offers_lookup ON availability_offers(canonical_id, region_code);")
            st.execute("CREATE INDEX IF NOT EXISTS idx_media_assets_canonical ON media_assets(canonical_id);")
        }

        conn.prepareStatement(
            "INSERT OR IGNORE INTO schema_migrations (version, applied_at) VALUES (2, ?)"
        ).use { ps ->
            ps.setLong(1, nowMs)
            ps.executeUpdate()
        }
    }
}
