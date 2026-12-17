package io.github.archunitlens.rules

import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.annotations.RequiresReadLock
import org.jetbrains.jps.model.java.JavaModuleSourceRootTypes

/**
 * Returns true when [file] lies under a production or test Java source root of a project module.
 *
 * ArchUnit analyzes compiled classes only, so Java files elsewhere in the project (resource directories, test data,
 * documentation snippets) are neither rule sources nor inspection targets. Resource roots are source roots of another
 * type and do not qualify. The Java source-root types match those used by the platform's Java highlighting check
 * (`JavaProjectRootsUtil.isOutsideJavaSourceRoot`), which also excludes Kotlin-only root types from Java sources.
 * The check reads the workspace model only, so it is cheap enough for editor hot paths.
 */
@RequiresReadLock
internal fun ProjectFileIndex.isInJavaSourceRoot(file: VirtualFile): Boolean = isUnderSourceRootOfType(file, JavaModuleSourceRootTypes.SOURCES)
