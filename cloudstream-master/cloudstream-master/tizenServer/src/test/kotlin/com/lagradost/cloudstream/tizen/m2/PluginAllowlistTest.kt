package com.lagradost.cloudstream.tizen.m2

import com.lagradost.cloudstream.tizen.TizenPluginManager
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PluginAllowlistTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun curatedPluginsDir(): File {
        val cwd = File(System.getProperty("user.dir"))
        val candidates = listOf(
            File(cwd, "tizen-server-data/plugins"),
            File(cwd, "../tizen-server-data/plugins")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate curated plugin directory from ${cwd.absolutePath}")
    }

    @Test
    fun `curated plugin jars match allowlist and arbitrary jars do not`() {
        val curatedDir = curatedPluginsDir()
        assertTrue(TizenPluginManager.isAllowlistedPlugin(File(curatedDir, "DailymotionProvider.jar")))
        assertTrue(TizenPluginManager.isAllowlistedPlugin(File(curatedDir, "InternetArchiveProvider.jar")))
        assertTrue(TizenPluginManager.isAllowlistedPlugin(File(curatedDir, "InvidiousProvider.jar")))
        assertTrue(TizenPluginManager.isAllowlistedPlugin(File(curatedDir, "TwitchProvider.jar")))
        assertTrue(TizenPluginManager.isAllowlistedPlugin(File(curatedDir, "YoutubeProvider.jar")))

        val rogueJar = tempFolder.newFile("RoguePlugin.jar").apply {
            writeText("not a curated plugin")
        }
        assertFalse(TizenPluginManager.isAllowlistedPlugin(rogueJar))

        val rogueCs3 = tempFolder.newFile("RoguePlugin.cs3").apply {
            writeText("not a curated plugin")
        }
        assertFalse(TizenPluginManager.isAllowlistedPlugin(rogueCs3))
    }
}
