package io.github.archunitlens.rules

import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile

/**
 * Matches rule-file locations against the "Excluded path fragments" setting.
 *
 * Each comma-separated entry is a sequence of directory names separated by `/` (or `\`). An entry excludes a file when
 * its directory names, taken relative to the file's content root, contain the entry's names as consecutive directory
 * segments. Matching is by whole segment, so `generated` matches `build/generated/Rules.java` but neither
 * `regenerated/Rules.java` nor a content root that itself lives under a `generated` directory. The file name is not
 * matched.
 */
internal class ScanExclusions private constructor(private val patterns: List<List<String>>) {
    /** Returns true when [directorySegments] (relative to the content root, excluding the file name) match an entry. */
    fun excludes(directorySegments: List<String>): Boolean = patterns.any { pattern ->
        pattern.size <= directorySegments.size &&
            (0..directorySegments.size - pattern.size).any { start ->
                pattern.indices.all { directorySegments[start + it] == pattern[it] }
            }
    }

    /** Returns true when [file] lies in an excluded directory below its content root. */
    fun excludes(file: VirtualFile, projectFileIndex: ProjectFileIndex): Boolean {
        if (patterns.isEmpty()) return false
        val root = projectFileIndex.getContentRootForFile(file) ?: return false
        val relative = VfsUtilCore.getRelativePath(file, root, '/') ?: return false
        return excludes(relative.split('/').dropLast(1))
    }

    companion object {
        fun parse(setting: String): ScanExclusions = ScanExclusions(
            setting.split(',')
                .map { entry -> entry.replace('\\', '/').split('/').map { it.trim() }.filter { it.isNotEmpty() } }
                .filter { it.isNotEmpty() },
        )
    }
}
