package io.github.archunitlens.rules

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import com.intellij.util.lang.JavaVersion
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import java.util.jar.Attributes
import java.util.jar.JarFile
import java.util.jar.Manifest

private const val CLASS_FILE_IMPORTER = "com/tngtech/archunit/core/importer/ClassFileImporter.class"
private const val ARCHUNIT_IMPLEMENTATION_TITLE = "com.tngtech.archunit"
private val LOG = logger<ProjectToolVersions>()

/**
 * The [VerdictBaseline] of a module as [ProjectToolVersions.baselineOf] read it. [complete] is `false` when a manifest
 * could not be read, so the baseline holds an unknown that a later read may resolve and must not be kept.
 */
internal data class BaselineRead(
    val baseline: VerdictBaseline,
    val complete: Boolean,
)

/**
 * Reads the versions of javac and ArchUnit that [VersionBehaviorTable] needs from the project model.
 *
 * The javac of a module is the JDK of its module SDK; the build tool may compile with another JDK, such as a Gradle
 * toolchain, which the project model does not show. An SDK of another type that runs Java, such as an Android SDK, is no
 * JDK, so its javac is unknown. The ArchUnit of a module is the ArchUnit JAR among the libraries on its test runtime
 * classpath, identified by its manifest. Anything else, such as ArchUnit sources in the project, two different ArchUnit
 * JARs, or a JDK whose version string does not parse, is unknown.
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

    /** The [VerdictBaseline] of the test classes in [module]. */
    @RequiresReadLock
    fun baselineOf(module: Module): BaselineRead {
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
        val javac = modules.mapTo(HashSet(), ::javacOf).sortedWith(nullsLast(naturalOrder()))
        val (archUnit, complete) = archUnitOf(module)
        return BaselineRead(VerdictBaseline(archUnit, javac), complete)
    }

    /**
     * The ArchUnit on the test runtime classpath of [module], or `null` when there is none or it is unknown, and whether
     * every ArchUnit manifest could be read.
     */
    private fun archUnitOf(module: Module): Pair<ArchUnitVersion?, Boolean> {
        val roots = ModuleRootManager.getInstance(module)
            .orderEntries()
            .recursively()
            .withoutSdk()
            .librariesOnly()
            .classes()
            .roots
        val versions = HashSet<ArchUnitVersion?>()
        var complete = true
        roots.forEach { root ->
            ProgressManager.checkCanceled()
            if (root.findFileByRelativePath(CLASS_FILE_IMPORTER) == null) return@forEach
            val manifest = readManifest(root)
            if (manifest == null) complete = false
            versions += manifest?.let(::archUnitVersion)
        }
        return versions.singleOrNull() to complete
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
 * The [VerdictBaseline] of each module, read once per state of the project roots. A module SDK, a library, or a module
 * dependency that changes also changes the project roots, so a new state reads every baseline again. A baseline with a
 * manifest that could not be read is read again on the next request. Only names and versions are held.
 */
internal class VerdictBaselines(private val project: Project) {
    private val cache = AtomicReference(Snapshot(rootModificationCount = -1))

    @RequiresReadLock
    fun of(moduleName: String?): VerdictBaseline {
        if (moduleName == null) return VerdictBaseline.UNKNOWN
        val count = ProjectRootModificationTracker.getInstance(project).modificationCount
        val snapshot = cache.get().takeIf { it.rootModificationCount == count }
            ?: Snapshot(count).also { cache.set(it) }
        snapshot.byModule[moduleName]?.let { return it }
        // Read outside the map, so other readers of the same module neither wait for the JAR reads nor block cancellation.
        val read = ModuleManager.getInstance(project).findModuleByName(moduleName)?.let(ProjectToolVersions::baselineOf)
            ?: BaselineRead(VerdictBaseline.UNKNOWN, complete = true)
        if (!read.complete) return read.baseline
        return snapshot.byModule.putIfAbsent(moduleName, read.baseline) ?: read.baseline
    }

    private class Snapshot(val rootModificationCount: Long) {
        val byModule = ConcurrentHashMap<String, VerdictBaseline>()
    }
}
