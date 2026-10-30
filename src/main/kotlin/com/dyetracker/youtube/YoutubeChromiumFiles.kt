package com.dyetracker.youtube

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** True when MCEF's folder [mcefDir] holds a finished Chromium install ([YoutubeConstants.INSTALL_MARKER]). */
internal fun chromiumInstalledIn(mcefDir: Path): Boolean = Files.exists(mcefDir.resolve(YoutubeConstants.INSTALL_MARKER))

/**
 * Delete MCEF's folder [mcefDir] and everything in it; nothing when it doesn't exist. Never follows
 * a link out of it: a link or a Windows junction, the folder itself included, is deleted, not what
 * it points to.
 *
 * @throws IOException when something in it can't be deleted, such as a file Chromium holds open.
 */
internal fun deleteChromiumDir(mcefDir: Path) {
    if (!Files.exists(mcefDir, LinkOption.NOFOLLOW_LINKS)) return
    if (isRedirect(mcefDir)) {
        Files.delete(mcefDir)
        return
    }
    Files.walkFileTree(
        mcefDir,
        object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                // walkFileTree doesn't follow symlinks, but it does enter a Windows junction.
                if (dir == mcefDir || !isRedirect(dir)) return FileVisitResult.CONTINUE
                Files.delete(dir)
                return FileVisitResult.SKIP_SUBTREE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        },
    )
}

/**
 * True when [path] is a link or junction: its real path isn't its real parent's entry of that name.
 * Comparing against the parent keeps a link higher up (such as a linked game folder) from counting.
 */
private fun isRedirect(path: Path): Boolean {
    if (Files.isSymbolicLink(path)) return true
    val absolute = path.toAbsolutePath()
    val parent = absolute.parent ?: return false
    return absolute.toRealPath() != parent.toRealPath().resolve(absolute.fileName)
}
