package com.lagradost.cloudstream.tizen.worker

import com.lagradost.cloudstream3.plugins.BasePlugin
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.lang.reflect.Modifier
import java.net.URLClassLoader
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipFile

@Serializable
data class WorkerRequest(
    val id: String,
    val nonce: String,
    val action: String, // ping, verifyManifest, verifyPlugin, probePlugin, probeEnv, shutdown
    val pluginPath: String? = null,
    val expectedSha256: String? = null,
    val query: String? = null
)

@Serializable
data class WorkerResponse(
    val id: String,
    val ok: Boolean,
    val result: String? = null,
    val error: String? = null
)

/**
 * Isolated child-JVM entry point for M7-A PluginWorker.
 * Runs with cleared environment (no DB/master.key/provider secrets) and bounded heap (-Xmx).
 */
object PluginWorkerMain {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val expectedNonce = args.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: run {
                System.err.println("Missing worker auth nonce")
                kotlin.system.exitProcess(2)
            }

        val reader = BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8))
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isBlank()) continue
            val resp = try {
                val req = json.decodeFromString<WorkerRequest>(line)
                if (req.nonce != expectedNonce) {
                    WorkerResponse(id = req.id, ok = false, error = "UNAUTHORIZED_WORKER_NONCE")
                } else {
                    handleRequest(req)
                }
            } catch (t: Throwable) {
                WorkerResponse(id = "unknown", ok = false, error = t.message ?: t::class.java.simpleName)
            }
            println(json.encodeToString(resp))
            System.out.flush()
            if (resp.ok && resp.result == "SHUTDOWN") {
                break
            }
        }
    }

    private fun handleRequest(req: WorkerRequest): WorkerResponse {
        return when (req.action) {
            "ping" -> WorkerResponse(id = req.id, ok = true, result = "PONG")
            "shutdown" -> WorkerResponse(id = req.id, ok = true, result = "SHUTDOWN")
            "verifyManifest" -> verifyManifest(req)
            "verifyPlugin" -> verifyPlugin(req)
            "probePlugin" -> probePlugin(req)
            "probeEnv" -> {
                // Used by isolation tests to prove DB/master.key/env secrets are absent in worker
                val hasMasterKeyEnv = !System.getenv("TIZEN_MASTER_KEY").isNullOrBlank()
                val hasAdminSecretEnv = !System.getenv("TIZEN_ADMIN_SECRET").isNullOrBlank()
                WorkerResponse(
                    id = req.id,
                    ok = true,
                    result = "masterKeyEnv=$hasMasterKeyEnv,adminSecretEnv=$hasAdminSecretEnv"
                )
            }
            else -> WorkerResponse(id = req.id, ok = false, error = "UNKNOWN_ACTION:${req.action}")
        }
    }

    private fun verifyManifest(req: WorkerRequest): WorkerResponse {
        val path = req.pluginPath?.let(::File)
            ?: return WorkerResponse(id = req.id, ok = false, error = "Missing pluginPath")
        if (!path.exists() || !path.isFile) {
            return WorkerResponse(id = req.id, ok = false, error = "Plugin file not found")
        }
        val actualHash = sha256(path)
        val expectedHash = req.expectedSha256?.trim()?.uppercase()
        if (!expectedHash.isNullOrBlank() && actualHash != expectedHash) {
            return WorkerResponse(id = req.id, ok = false, error = "SHA256_MISMATCH")
        }
        return try {
            val hasManifest = ZipFile(path).use { zip -> zip.getEntry("manifest.json") != null }
            if (!hasManifest) {
                WorkerResponse(id = req.id, ok = false, error = "MISSING_MANIFEST_JSON")
            } else {
                WorkerResponse(id = req.id, ok = true, result = actualHash)
            }
        } catch (_: ZipException) {
            WorkerResponse(id = req.id, ok = false, error = "INVALID_ARCHIVE")
        } catch (t: Throwable) {
            WorkerResponse(id = req.id, ok = false, error = "INVALID_ARCHIVE:${t.message ?: t::class.java.simpleName}")
        }
    }

    private fun verifyPlugin(req: WorkerRequest): WorkerResponse {
        val path = req.pluginPath?.let(::File)
            ?: return WorkerResponse(id = req.id, ok = false, error = "Missing pluginPath")
        if (!path.exists() || !path.isFile) {
            return WorkerResponse(id = req.id, ok = false, error = "Plugin file not found")
        }
        val actualHash = sha256(path)
        val expectedHash = req.expectedSha256?.trim()?.uppercase()
        if (!expectedHash.isNullOrBlank() && actualHash != expectedHash) {
            return WorkerResponse(id = req.id, ok = false, error = "SHA256_MISMATCH")
        }
        return try {
            var entryCount = 0
            ZipFile(path).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.isDirectory) {
                        entryCount++
                    }
                }
            }
            if (entryCount == 0) {
                WorkerResponse(id = req.id, ok = false, error = "EMPTY_ARCHIVE")
            } else {
                WorkerResponse(id = req.id, ok = true, result = actualHash)
            }
        } catch (_: ZipException) {
            WorkerResponse(id = req.id, ok = false, error = "INVALID_ARCHIVE")
        } catch (t: Throwable) {
            WorkerResponse(id = req.id, ok = false, error = "INVALID_ARCHIVE:${t.message ?: t::class.java.simpleName}")
        }
    }

    private fun probePlugin(req: WorkerRequest): WorkerResponse {
        val path = req.pluginPath?.let(::File)
            ?: return WorkerResponse(id = req.id, ok = false, error = "Missing pluginPath")
        if (!path.exists() || !path.isFile) {
            return WorkerResponse(id = req.id, ok = false, error = "Plugin file not found")
        }
        val actualHash = sha256(path)
        val expectedHash = req.expectedSha256?.trim()?.uppercase()
        if (!expectedHash.isNullOrBlank() && actualHash != expectedHash) {
            return WorkerResponse(id = req.id, ok = false, error = "SHA256_MISMATCH")
        }
        return try {
            ZipFile(path).use { zip ->
                val manifestEntry = zip.getEntry("manifest.json")
                val manifestClassName = if (manifestEntry != null) {
                    val text = zip.getInputStream(manifestEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    runCatching { json.decodeFromString<BasePlugin.Manifest>(text).pluginClassName }.getOrNull()
                } else {
                    null
                }

                val loader = URLClassLoader(arrayOf(path.toURI().toURL()), PluginWorkerMain::class.java.classLoader)
                try {
                    if (!manifestClassName.isNullOrBlank()) {
                        val cls = loader.loadClass(manifestClassName)
                        if (!BasePlugin::class.java.isAssignableFrom(cls) || Modifier.isAbstract(cls.modifiers)) {
                            return WorkerResponse(id = req.id, ok = false, error = "INVALID_PLUGIN_CLASS")
                        }
                        cls.getDeclaredConstructor()
                        return WorkerResponse(id = req.id, ok = true, result = manifestClassName)
                    }

                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val name = entry.name
                        if (!entry.isDirectory &&
                            name.endsWith(".class") &&
                            !name.contains("$") &&
                            name != "module-info.class" &&
                            !name.startsWith("META-INF/")
                        ) {
                            val fqcn = name.removeSuffix(".class").replace('/', '.')
                            val cls = runCatching { loader.loadClass(fqcn) }.getOrNull() ?: continue
                            if (BasePlugin::class.java.isAssignableFrom(cls) && !Modifier.isAbstract(cls.modifiers)) {
                                cls.getDeclaredConstructor()
                                return WorkerResponse(id = req.id, ok = true, result = fqcn)
                            }
                        }
                    }
                    WorkerResponse(id = req.id, ok = false, error = "NO_BASE_PLUGIN_CLASS")
                } finally {
                    runCatching { loader.close() }
                }
            }
        } catch (_: ZipException) {
            WorkerResponse(id = req.id, ok = false, error = "INVALID_ARCHIVE")
        } catch (t: Throwable) {
            WorkerResponse(id = req.id, ok = false, error = "INVALID_PLUGIN_CLASS:${t.message ?: t::class.java.simpleName}")
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02X".format(it) }
    }
}
