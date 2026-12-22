package android.content

import android.content.res.Resources
import java.io.File

open class Context(
    private val dataDir: File = File("tizen-server-data")
) {
    val filesDir: File
        get() = dataDir.apply { mkdirs() }

    val cacheDir: File
        get() = File(dataDir, "cache").apply { mkdirs() }

    val applicationContext: Context
        get() = this

    val resources: Resources
        get() = Resources()
}
