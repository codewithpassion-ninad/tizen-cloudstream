package com.lagradost.cloudstream.tizen.db

import com.lagradost.cloudstream.tizen.config.ServerConfig
import com.lagradost.cloudstream.tizen.security.CryptoService
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class DatabaseManager(
    private val dbPath: File
) {
    private val writeLock = ReentrantLock()
    private val jdbcUrl: String

    init {
        Class.forName("org.sqlite.JDBC")
        dbPath.parentFile?.mkdirs()
        jdbcUrl = "jdbc:sqlite:${dbPath.absolutePath}"
    }

    constructor(config: ServerConfig) : this(config.dbPath)

    fun initialize(crypto: CryptoService): Int {
        writeLock.withLock {
            openConnection().use { conn ->
                configureConnection(conn, enableWal = true)
            }
        }
        return withTransaction { conn ->
            Migrations.migrate(conn, crypto)
        }
    }

    fun <T> withConnection(block: (Connection) -> T): T {
        return openConnection().use { conn ->
            block(conn)
        }
    }

    fun <T> withTransaction(block: (Connection) -> T): T {
        return writeLock.withLock {
            openConnection().use { conn ->
                conn.autoCommit = false
                try {
                    val result = block(conn)
                    conn.commit()
                    result
                } catch (t: Throwable) {
                    runCatching { conn.rollback() }
                    throw t
                } finally {
                    runCatching { conn.autoCommit = true }
                }
            }
        }
    }

    fun currentMigrationVersion(): Int {
        return withConnection { conn ->
            conn.createStatement().use { st ->
                val rs = st.executeQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='schema_migrations'"
                )
                if (!rs.next()) return@withConnection 0
            }
            conn.createStatement().use { st ->
                val rs = st.executeQuery("SELECT COALESCE(MAX(version), 0) FROM schema_migrations")
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }

    fun exportBackup(targetFile: File) {
        writeLock.withLock {
            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) {
                targetFile.delete()
            }
            openConnection().use { conn ->
                conn.createStatement().use { st ->
                    val escapedPath = targetFile.absolutePath.replace("'", "''")
                    st.execute("VACUUM INTO '$escapedPath';")
                }
            }
        }
    }

    private fun openConnection(): Connection {
        val conn = DriverManager.getConnection(jdbcUrl)
        configureConnection(conn, enableWal = false)
        return conn
    }

    companion object {
        const val BUSY_TIMEOUT_MS = 5000

        internal fun configureConnection(conn: Connection, enableWal: Boolean = false) {
            conn.createStatement().use { st ->
                st.execute("PRAGMA foreign_keys = ON;")
                st.execute("PRAGMA busy_timeout = $BUSY_TIMEOUT_MS;")
                if (enableWal) {
                    st.execute("PRAGMA journal_mode = WAL;")
                }
            }
        }
    }
}
