package io.github.archunitlens.rules

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import com.intellij.util.lang.JavaVersion
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.Attributes
import java.util.jar.JarFile
import java.util.jar.Manifest

private const val CLASS_FILE_IMPORTER = "com/tngtech/archunit/core/importer/ClassFileImporter.class"
private const val ARCHUNIT_IMPLEMENTATION_TITLE = "com.tngtech.archunit"
private val LOG = logger<ProjectToolVersions>()

/** What a library root on a test runtime classpath holds, as [ProjectToolVersions.contentOf] reads it. */
internal sealed interface LibraryRootContent {
    /** A root without the class file importer of ArchUnit. */
    data object NoArchUnit : LibraryRootContent

    /** A root with the class file importer of ArchUnit, of [version], or `null` when its manifest names no release. */
    data class ArchUnit(
        val version: ArchUnitVersion?,
    ) : LibraryRootContent

    /** A root with the class file importer of ArchUnit whose manifest cannot be read; a later read may succeed. */
    data object UnreadableArchUnit : LibraryRootContent
}

/**
 * Reads the versions of javac and ArchUnit that [VersionBehaviorTable] needs from the project model.
 *
 * The javac of a module is the JDK of its module SDK; the build tool may compile with another JDK, such as a Gradle
 * toolchain, which the project model does not show. An SDK of another type that runs Java, such as an Android SDK, is no
 * JDK, so its javac is unknown. The ArchUnit of a module is the ArchUnit JAR among the libraries on its test runtime
 * classpath, identified by its manifest; several JARs count as the version that [VersionBehaviorTable.sharedVersion] takes
 * for them. Anything else, such as ArchUnit sources in the project or a JDK whose version string does not parse, is
 * unknown.
 */
internal object ProjectToolVersions {
    /** The javac feature version of the module that compiles [element], or `null` when it is unknown. */
    @RequiresReadLock
    fun javacOf(element: PsiElement): Int? = ModuleUtilCore.findModuleForPsiElement(element)?.let(::javacOf)

    /** The feature version of the JDK of [module]'s SDK, or `null` when the SDK is no JDK or its version is unknown. */
    @RequiresReadLock
    fun javacOf(module: Module): Int? {
        val sdk = ModuleRootManager.getInstance(module).sdk ?: return null
        if (sdk.sdkType !is JavaSdk) return null
        return javacFeatureOf(sdk.versionString)
    }

    /** The feature version that a JDK version string such as `java version "17.0.2"` names. */
    fun javacFeatureOf(versionString: String?): Int? = versionString?.let(JavaVersion::tryParse)?.feature

    /** The javac versions of [module] and of the modules it depends on, which compile its test runtime classpath. */
    @RequiresReadLock
    fun javacOfClasspath(module: Module): List<Int?> {
        val modules = linkedSetOf(module)
        ModuleRootManager.getInstance(module)
            .orderEntries()
            .recursively()
            .withoutSdk()
            .withoutLibraries()
            .forEachModule {
                modules.add(it)
                true
            }
        return modules.mapTo(HashSet(), ::javacOf).sortedWith(nullsLast(naturalOrder()))
    }

    /** The library roots on the test runtime classpath of [module]. */
    @RequiresReadLock
    fun libraryRootsOf(module: Module): Array<VirtualFile> = ModuleRootManager.getInstance(module)
        .orderEntries()
        .recursively()
        .withoutSdk()
        .librariesOnly()
        .classes()
        .usingCache()
        .roots

    /**
     * The release of the ArchUnit JAR that holds the compiled [element], as its manifest names it; `null` when [element]
     * is a source declaration, lies in no library root with ArchUnit, or the manifest names no release.
     */
    @RequiresReadLock
    fun archUnitHolding(element: PsiElement): ArchUnitVersion? {
        val file = element.containingFile?.virtualFile ?: return null
        val root = ProjectFileIndex.getInstance(element.project).getClassRootForFile(file) ?: return null
        return (contentOf(root) as? LibraryRootContent.ArchUnit)?.version
    }

    /** Whether [root] holds ArchUnit and, if so, the version that its manifest names. */
    @RequiresReadLock
    fun contentOf(root: VirtualFile): LibraryRootContent {
        if (root.findFileByRelativePath(CLASS_FILE_IMPORTER) == null) return LibraryRootContent.NoArchUnit
        val manifest = readManifest(root) ?: return LibraryRootContent.UnreadableArchUnit
        return LibraryRootContent.ArchUnit(archUnitVersion(manifest))
    }

    /** The main attributes of the manifest of [root]; empty when it has none, `null` when it cannot be read. */
    private fun readManifest(root: VirtualFile): Attributes? {
        val manifestFile = root.findFileByRelativePath(JarFile.MANIFEST_NAME) ?: return Attributes()
        return try {
            manifestFile.inputStream.use { Manifest(it).mainAttributes }
        } catch (e: IOException) {
            LOG.debug("Cannot read the manifest of ${root.url}; its ArchUnit version is unknown until it can be read", e)
            null
        }
    }

    private fun archUnitVersion(attributes: Attributes): ArchUnitVersion? {
        if (attributes.getValue(Attributes.Name.IMPLEMENTATION_TITLE) != ARCHUNIT_IMPLEMENTATION_TITLE) return null
        return ArchUnitVersion.parse(attributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION))
    }
}

/**
 * The [VerdictBaseline] of a module, read from the project model on every request; only what each library JAR holds is
 * kept, under the URL of its root and the modification stamp and length of the JAR file.
 *
 * The module is found by its name, and its SDKs and library roots are read from it, on every request: a module rename
 * changes no project root, so anything kept under a module name could give a module the versions of the module that
 * had its name before. A JAR overwritten in place gets a new modification stamp and is read again. A root that is no
 * JAR, such as a directory of classes, and a manifest that cannot be read are not kept. Only URLs, stamps, and versions
 * are held.
 */
internal class VerdictBaselines(private val project: Project) {
    private val jars = ConcurrentHashMap<String, KeptJar>()

    @RequiresReadLock
    fun of(moduleName: String?): VerdictBaseline {
        val module = moduleName?.let(ModuleManager.getInstance(project)::findModuleByName) ?: return VerdictBaseline.UNKNOWN
        val versions = HashSet<ArchUnitVersion?>()
        ProjectToolVersions.libraryRootsOf(module).forEach { root ->
            ProgressManager.checkCanceled()
            when (val content = contentOf(root)) {
                LibraryRootContent.NoArchUnit -> Unit
                is LibraryRootContent.ArchUnit -> versions += content.version
                LibraryRootContent.UnreadableArchUnit -> versions += null
            }
        }
        return VerdictBaseline(VersionBehaviorTable.sharedVersion(versions), ProjectToolVersions.javacOfClasspath(module))
    }

    private fun contentOf(root: VirtualFile): LibraryRootContent {
        val jar = VfsUtilCore.getVirtualFileForJar(root) ?: return ProjectToolVersions.contentOf(root)
        val state = JarState(jar.modificationStamp, jar.length)
        jars[root.url]?.takeIf { it.state == state }?.let { return it.content }
        // Read outside the map, so other readers of the same JAR neither wait for the read nor block cancellation.
        val content = ProjectToolVersions.contentOf(root)
        if (content != LibraryRootContent.UnreadableArchUnit) jars[root.url] = KeptJar(state, content)
        return content
    }

    private data class JarState(
        val modificationStamp: Long,
        val length: Long,
    )

    private class KeptJar(
        val state: JarState,
        val content: LibraryRootContent,
    )
}
