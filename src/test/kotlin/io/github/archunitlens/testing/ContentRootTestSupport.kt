package io.github.archunitlens.testing

import com.intellij.openapi.module.Module
import com.intellij.openapi.roots.ContentEntry
import com.intellij.openapi.roots.ModifiableRootModel
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import org.jetbrains.jps.model.java.JavaResourceRootType
import org.jetbrains.jps.model.java.JavaSourceRootType
import org.jetbrains.jps.model.java.JpsJavaExtensionService
import org.jetbrains.jps.model.module.JpsModuleSourceRootType

/** How a directory that is a content root of the light-fixture module is marked. */
enum class ContentRootKind(
    internal val rootType: JpsModuleSourceRootType<*>?,
    internal val generated: Boolean = false,
) {
    /** Plain content, as for test data or documentation: not a source root. */
    CONTENT(null),
    PRODUCTION_SOURCE(JavaSourceRootType.SOURCE),

    /** A production source root that the project model marks as generated, as an annotation processor output. */
    GENERATED_PRODUCTION_SOURCE(JavaSourceRootType.SOURCE, generated = true),
    TEST_SOURCE(JavaSourceRootType.TEST_SOURCE),
    PRODUCTION_RESOURCE(JavaResourceRootType.RESOURCE),
}

/**
 * Creates the directory [name] next to the light fixture's source root, registers it as a content root of [module]
 * with [kind], runs [action], and removes the content root and directory again so later tests of the shared light
 * project see the original layout.
 */
fun <T> CodeInsightTestFixture.withContentRoot(
    module: Module,
    name: String,
    kind: ContentRootKind,
    action: (VirtualFile) -> T,
): T {
    val fixtureRoot = requireNotNull(tempDirFixture.getFile("")) { "Expected fixture source root" }
    val fileSystemRoot = requireNotNull(fixtureRoot.parent) { "Expected temp file system root" }
    val root = VfsTestUtil.createDir(fileSystemRoot, name)
    try {
        module.updateRoots { model ->
            val entry = model.addContentEntry(root)
            entry.addSourceFolderOf(root, kind)
        }
        IndexingTestUtil.waitUntilIndexesAreReady(module.project)
        return action(root)
    } finally {
        module.updateRoots { model -> model.contentEntries.filter { it.file == root }.forEach(model::removeContentEntry) }
        VfsTestUtil.deleteFile(root)
    }
}

/**
 * Creates the directory [name] next to the light fixture's source root as a content root of [module] whose source
 * folders are the directories that [sourceFolders] names by path relative to it, each marked with its kind, as Maven
 * and Gradle lay out a build project (`src/main/java`, `src/test/java`). Runs [action] with the content root, then
 * removes the content root and the directory again.
 */
fun <T> CodeInsightTestFixture.withSourceFolders(
    module: Module,
    name: String,
    sourceFolders: Map<String, ContentRootKind>,
    action: (VirtualFile) -> T,
): T {
    val fixtureRoot = requireNotNull(tempDirFixture.getFile("")) { "Expected fixture source root" }
    val fileSystemRoot = requireNotNull(fixtureRoot.parent) { "Expected temp file system root" }
    val root = VfsTestUtil.createDir(fileSystemRoot, name)
    try {
        val folders = sourceFolders.map { (path, kind) -> VfsTestUtil.createDir(root, path) to kind }
        module.updateRoots { model ->
            val entry = model.addContentEntry(root)
            folders.forEach { (folder, kind) -> entry.addSourceFolderOf(folder, kind) }
        }
        IndexingTestUtil.waitUntilIndexesAreReady(module.project)
        return action(root)
    } finally {
        module.updateRoots { model -> model.contentEntries.filter { it.file == root }.forEach(model::removeContentEntry) }
        VfsTestUtil.deleteFile(root)
    }
}

/**
 * Re-marks the content root [root] of this module as [kind] without touching any file in it, as the IDE's
 * "Mark Directory as" actions do.
 */
fun Module.markContentRoot(
    root: VirtualFile,
    kind: ContentRootKind,
) {
    updateRoots { model ->
        val entry = model.contentEntries.single { it.file == root }
        entry.sourceFolders.forEach(entry::removeSourceFolder)
        entry.addSourceFolderOf(root, kind)
    }
    IndexingTestUtil.waitUntilIndexesAreReady(project)
}

/** Re-marks the source folder [folder] inside a content root of this module as [kind], as "Mark Directory as" does. */
fun Module.markSourceFolder(
    folder: VirtualFile,
    kind: ContentRootKind,
) {
    updateRoots { model ->
        val entry = model.contentEntries.single { entry -> entry.sourceFolders.any { it.file == folder } }
        entry.sourceFolders.filter { it.file == folder }.forEach(entry::removeSourceFolder)
        entry.addSourceFolderOf(folder, kind)
    }
    IndexingTestUtil.waitUntilIndexesAreReady(project)
}

private fun ContentEntry.addSourceFolderOf(
    root: VirtualFile,
    kind: ContentRootKind,
) {
    when {
        kind.generated -> addSourceFolder(
            root,
            JavaSourceRootType.SOURCE,
            JpsJavaExtensionService.getInstance().createSourceRootProperties("", true),
        )
        kind.rootType != null -> addSourceFolder(root, kind.rootType)
    }
}

private fun Module.updateRoots(change: (ModifiableRootModel) -> Unit) {
    ModuleRootModificationUtil.updateModel(this) { change(it) }
}
