package io.github.archunitlens.rules

import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.annotations.RequiresReadLock

/**
 * Decides which indexed rule candidates discovery skips.
 *
 * A file in a source root that the project model marks as generated is always skipped, independent of the scan
 * exclusion setting. The setting adds exclusions: each comma-separated entry is a sequence of directory names separated
 * by `/` (or `\`), and it excludes a file when the file's directory names inside the project contain the entry's names
 * as consecutive whole segments. The path inside the project is taken relative to the topmost content root that
 * contains the file, normally the project directory. So `generated` matches `build/generated/Rules.java` and a content
 * root nested below a `generated` directory, but neither `regenerated/Rules.java` nor a `generated` directory above the
 * topmost content root. The file name is not matched.
 */
internal class ScanExclusions private constructor(private val patterns: List<List<String>>) {
    /** Returns true when [directorySegments] (inside the project, excluding the file name) match an entry. */
    fun excludes(directorySegments: List<String>): Boolean = patterns.any { pattern ->
        pattern.size <= directorySegments.size &&
            (0..directorySegments.size - pattern.size).any { start ->
                pattern.indices.all { directorySegments[start + it] == pattern[it] }
            }
    }

    /** Returns why discovery skips [file], or null when the file is scanned. */
    @RequiresReadLock
    fun exclusionReason(
        file: VirtualFile,
        projectFileIndex: ProjectFileIndex,
    ): ScanExclusionReason? = when {
        projectFileIndex.isInGeneratedSources(file) -> ScanExclusionReason.GENERATED_SOURCE_ROOT
        patterns.isNotEmpty() && excludes(directorySegmentsInProject(file, projectFileIndex)) ->
            ScanExclusionReason.EXCLUDED_DIRECTORY
        else -> null
    }

    companion object {
        fun parse(setting: String): ScanExclusions = ScanExclusions(
            setting.split(',')
                .map { entry -> entry.replace('\\', '/').split('/').map { it.trim() }.filter { it.isNotEmpty() } }
                .filter { it.isNotEmpty() },
        )
    }
}

/**
 * Why discovery skips an indexed rule candidate.
 */
internal enum class ScanExclusionReason {
    /** The file lies in a source root that the project model marks as generated. */
    GENERATED_SOURCE_ROOT,

    /** A directory in the file's path inside the project matches an entry of the scan exclusion setting. */
    EXCLUDED_DIRECTORY,
}

private fun directorySegmentsInProject(
    file: VirtualFile,
    projectFileIndex: ProjectFileIndex,
): List<String> {
    val root = topmostContentRoot(file, projectFileIndex) ?: return emptyList()
    val relativePath = VfsUtilCore.getRelativePath(file, root, '/') ?: return emptyList()
    return relativePath.split('/').dropLast(1)
}

/**
 * Walks from the innermost content root of [file] to the outermost content root that encloses it.
 *
 * Build-tool imports register source directories below the build directory as content roots of their own, so the
 * innermost content root would hide `build/generated` and every other directory between it and the project directory.
 * The walk ignores exclusions because the enclosing content root normally excludes the build directory.
 */
private fun topmostContentRoot(
    file: VirtualFile,
    projectFileIndex: ProjectFileIndex,
): VirtualFile? {
    var root = projectFileIndex.getContentRootForFile(file, false) ?: return null
    while (true) {
        val enclosing = root.parent?.let { projectFileIndex.getContentRootForFile(it, false) }
        if (enclosing == null || !VfsUtilCore.isAncestor(enclosing, root, true)) return root
        root = enclosing
    }
}
