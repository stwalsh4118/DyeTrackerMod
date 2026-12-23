package com.dyetracker.youtube

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.io.path.ExperimentalPathApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The install check and the removal of MCEF's folder (task 83-6). */
@OptIn(ExperimentalPathApi::class)
class YoutubeChromiumFilesTest {

    private val sandbox: Path = createTempDirectory("youtube-chromium-test")
    private val mcefDir: Path = sandbox.resolve(YoutubeConstants.MCEF_DIR_NAME)

    @AfterTest
    fun cleanUp() {
        sandbox.deleteRecursively()
    }

    @Test
    fun `installed only when the install marker exists`() {
        assertFalse(chromiumInstalledIn(mcefDir), "no folder")
        Files.createDirectories(mcefDir.resolve(JCEF_DIR))
        assertFalse(chromiumInstalledIn(mcefDir), "folder without the marker: a download that didn't finish")
        Files.createFile(mcefDir.resolve(YoutubeConstants.INSTALL_MARKER))
        assertTrue(chromiumInstalledIn(mcefDir))
    }

    @Test
    fun `delete removes the whole folder`() {
        Files.createDirectories(mcefDir.resolve(JCEF_DIR))
        Files.createDirectories(mcefDir.resolve(CACHE_DIR).resolve("Default"))
        Files.writeString(mcefDir.resolve(YoutubeConstants.INSTALL_MARKER), "")
        Files.writeString(mcefDir.resolve(CACHE_DIR).resolve("Default").resolve("Cookies"), "x")

        deleteChromiumDir(mcefDir)

        assertFalse(Files.exists(mcefDir))
        assertTrue(Files.isDirectory(sandbox), "the config folder itself stays")
    }

    @Test
    fun `delete of a missing folder does nothing`() {
        deleteChromiumDir(mcefDir)
        assertFalse(Files.exists(mcefDir))
    }

    @Test
    fun `delete never follows a link out of the folder`() {
        val outside = Files.createDirectories(sandbox.resolve("outside"))
        val kept = Files.writeString(outside.resolve("keep.txt"), "keep")
        Files.createDirectories(mcefDir)
        Files.createSymbolicLink(mcefDir.resolve(CACHE_DIR), outside)

        deleteChromiumDir(mcefDir)

        assertFalse(Files.exists(mcefDir, LinkOption.NOFOLLOW_LINKS))
        assertTrue(Files.exists(kept), "the link's target is untouched")
    }

    @Test
    fun `delete of a folder that is itself a link removes only the link`() {
        val outside = Files.createDirectories(sandbox.resolve("outside"))
        val kept = Files.writeString(outside.resolve("keep.txt"), "keep")
        Files.createSymbolicLink(mcefDir, outside)

        deleteChromiumDir(mcefDir)

        assertFalse(Files.exists(mcefDir, LinkOption.NOFOLLOW_LINKS))
        assertTrue(Files.exists(kept), "the link's target is untouched")
    }

    private companion object {
        const val JCEF_DIR = "jcef"
        const val CACHE_DIR = "cache"
    }
}
