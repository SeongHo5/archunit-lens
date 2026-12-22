package io.github.archunitlens.rules

import com.intellij.openapi.externalSystem.ExternalSystemModulePropertyManager
import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.CompilerModuleExtension
import com.intellij.openapi.roots.DependencyScope
import com.intellij.openapi.roots.ExportableOrderEntry
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.OrderEntry
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.util.concurrency.annotations.RequiresReadLock
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * What decides whether an execution path imports a file, read once per file by [fileContextOf]: its package, the
 * innermost source root it lies in (`null` outside every source root, where nothing is compiled), the [layout] of that
 * root, and the name of the class file of its top-level class ([classFileName], `package-info` for a `package-info.java`).
 * It holds strings only, so it can be kept and compared.
 */
internal data class FileContext(
    val packageName: String,
    val sourceRootUrl: String?,
    val layout: SourceRootLayout? = null,
    val classFileName: String = "",
)

/** The [FileContext] of [file], whose package is [packageName]. */
@RequiresReadLock
internal fun fileContextOf(
    project: Project,
    file: VirtualFile,
    packageName: String,
): FileContext {
    val index = ProjectFileIndex.getInstance(project)
    val root = index.getSourceRootForFile(file)
    val layout = root?.let {
        val test = index.isInTestSourceContent(file)
        val module = index.getModuleForFile(file)
        SourceRootLayout.of(it.path, test, module?.name, module?.let { m -> compilerOutputPath(m, test) })
    }
    return FileContext(
        packageName = packageName,
        sourceRootUrl = root?.url,
        layout = layout,
        classFileName = file.nameWithoutExtension,
    )
}

/**
 * The output directory the project model gives the production or [test] classes of [module], as the Maven or Gradle
 * import sets it from a custom `testOutputDirectory` or build directory, or `null` when it has none.
 */
private fun compilerOutputPath(
    module: Module,
    test: Boolean,
): String? {
    val extension = CompilerModuleExtension.getInstance(module) ?: return null
    val url = if (test) extension.compilerOutputUrlForTests else extension.compilerOutputUrl
    return url?.let(VfsUtilCore::urlToPath)?.trimEnd('/')?.takeIf { it.isNotEmpty() }
}

/**
 * Where the builds that can run a test write the classes of one source root, as far as the root's place and the
 * project model tell. Maven and Gradle lay sources out as `<base>/src/<sourceSet>/<language>`; for such a root [base]
 * and [sourceSet] come from its path. For any other root [base] is the root's parent and [sourceSet] is `null`. [test]
 * tells whether the project model marks the root as a test root, [module] names the module it belongs to, and
 * [outputDirectory] is the output directory the project model gives the root's classes, if any.
 */
internal data class SourceRootLayout(
    val base: String,
    val sourceSet: String?,
    val language: String?,
    val test: Boolean,
    val module: String?,
    val outputDirectory: String? = null,
) {
    /**
     * The output directories of the classes of this root, one per build: Gradle (`build/classes/<language>/<sourceSet>`),
     * Maven (`target/classes`, `target/test-classes`), and IntelliJ IDEA's own build (`out/production/<module>`,
     * `out/test/<module>`, and `out/<sourceSet>/classes` for a Gradle source set it builds itself), and the
     * [outputDirectory] of the project model, which a custom build or output directory moves. For a root outside the
     * convention the Gradle source set is not known: [UNKNOWN_SOURCE_SET] stands for any name ArchUnit does not count
     * as test, [UNKNOWN_TEST_SOURCE_SET] for a name that only ArchUnit 1.5.0 and later count as test, and `testFixtures`
     * for a source set `DoNotIncludeGradleTestFixtures` leaves out.
     */
    fun classDirectories(): List<String> = buildList {
        val outputKind = if (test) "test" else "production"
        if (sourceSet != null) {
            add("$base/build/classes/$language/$sourceSet")
            add("$base/target/${if (sourceSet == "test" || (sourceSet != "main" && test)) "test-classes" else "classes"}")
            add("$base/out/$outputKind/${module ?: "classes"}")
            if (sourceSet != "main" && sourceSet != "test") add("$base/out/$sourceSet/classes")
        } else {
            add("$base/build/classes/java/$UNKNOWN_SOURCE_SET")
            add("$base/build/classes/java/$UNKNOWN_TEST_SOURCE_SET")
            add("$base/build/classes/java/$TEST_FIXTURES_SOURCE_SET")
            add("$base/target/${if (test) "test-classes" else "classes"}")
            add("$base/out/$outputKind/${module ?: "classes"}")
        }
        outputDirectory?.let(::add)
    }.distinct()

    /**
     * The JARs a build can put the classes of this root in when another build project consumes them: the main JAR, or
     * for a test root the Maven `tests` JAR, or for the Gradle `testFixtures` source set its `test-fixtures` JAR.
     */
    fun jarFiles(): List<String> {
        val name = base.substringAfterLast('/')
        return when {
            sourceSet == TEST_FIXTURES_SOURCE_SET -> listOf("$base/build/libs/$name-test-fixtures.jar")
            test -> listOf("$base/target/$name-tests.jar", "$base/build/libs/$name-tests.jar")
            else -> listOf("$base/target/$name.jar", "$base/build/libs/$name.jar")
        }
    }

    /**
     * Whether a test class of [runnable] reads the classes of this root from their output directory in every build.
     * Within one build project, the `test` source set reads the `main` output directory and every source set reads its
     * own; a module that is not laid out by convention reads its own output directories. Any other build project, and
     * the `testFixtures` source set even of the same project, can be on the test classpath as a JAR: Gradle puts the
     * JAR of a project dependency on the runtime classpath, as does a test suite that depends on `project()`, and Maven
     * does in a reactor build that runs `package`.
     */
    fun readFromDirectoryBy(runnable: SourceRootLayout?): Boolean {
        if (runnable == null) return false
        if (sourceSet == null || runnable.sourceSet == null) return module != null && module == runnable.module
        return base == runnable.base && (sourceSet == runnable.sourceSet || (sourceSet == "main" && runnable.sourceSet == "test"))
    }

    companion object {
        /** The layout of the source root at [rootPath], a path with `/` separators. */
        fun of(
            rootPath: String,
            test: Boolean,
            module: String?,
            outputDirectory: String? = null,
        ): SourceRootLayout {
            val conventional = CONVENTIONAL_SOURCE_ROOT.matchEntire(rootPath)
            return if (conventional != null) {
                val (base, sourceSet, language) = conventional.destructured
                SourceRootLayout(base, sourceSet, language, test, module, outputDirectory)
            } else {
                SourceRootLayout(rootPath.substringBeforeLast('/', ""), null, null, test, module, outputDirectory)
            }
        }
    }
}

/**
 * Whether every one of [options] includes this file for a test class of [runnable], whatever build runs it. The test
 * options use the test location patterns of [archUnit], the ArchUnit version of the path's module; when it is unknown,
 * the file must be included under both generations ([TestLocationPatterns.forArchUnit]). The file is placed at each of
 * the locations its root's [SourceRootLayout] allows, in the output directories and, unless
 * [SourceRootLayout.readFromDirectoryBy] proves that the test class reads them from there, in JARs; an option that
 * leaves out one of them gives no warning. Without a known layout, or with no option, nothing is proven beyond the
 * package scope.
 */
internal fun FileContext.isIncludedBy(
    options: Set<BuiltInImportOption>,
    runnable: SourceRootLayout?,
    archUnit: ArchUnitVersion?,
): Boolean {
    if (options.isEmpty()) return true
    val locations = classLocations(runnable) ?: return false
    return TestLocationPatterns.forArchUnit(archUnit).all { patterns ->
        locations.all { location -> options.all { it.includes(location, patterns) } }
    }
}

/**
 * Whether [options] leave this file out for a test class of [runnable], whatever build runs it: at each of the locations
 * that [isIncludedBy] considers, one of them does not include it. Neither holds for a file that only some builds leave out.
 */
internal fun FileContext.isLeftOutBy(
    options: Set<BuiltInImportOption>,
    runnable: SourceRootLayout?,
    archUnit: ArchUnitVersion?,
): Boolean {
    val locations = classLocations(runnable) ?: return false
    return TestLocationPatterns.forArchUnit(archUnit).all { patterns ->
        locations.none { location -> options.all { it.includes(location, patterns) } }
    }
}

/**
 * The locations a test class of [runnable] can read the top-level class of this file from, or `null` without a known
 * layout; see [isIncludedBy].
 */
internal fun FileContext.classLocations(runnable: SourceRootLayout?): List<ClassLocation>? {
    val layout = layout ?: return null
    val relativePath = (if (packageName.isEmpty()) "" else packageName.replace('.', '/') + "/") + "$classFileName.class"
    val directories = layout.classDirectories().map { ClassLocation("file:${it.withLeadingSlash()}/$relativePath", jar = false) }
    if (layout.readFromDirectoryBy(runnable)) return directories
    return directories + layout.jarFiles().map { ClassLocation("jar:file:${it.withLeadingSlash()}!/$relativePath", jar = true) }
}

private fun String.withLeadingSlash(): String = if (startsWith('/')) this else "/$this"

/** `<base>/src/<sourceSet>/<language>`, the source root layout of Maven and Gradle. */
private val CONVENTIONAL_SOURCE_ROOT = Regex("(.*)/src/([^/]+)/([^/]+)")

private const val UNKNOWN_SOURCE_SET = "unknown"
private const val UNKNOWN_TEST_SOURCE_SET = "unknownTest"
private const val TEST_FIXTURES_SOURCE_SET = "testFixtures"

/**
 * Which source roots are on the test runtime classpath of which module, read once per module for the life of one scan
 * snapshot, and the [SourceRootLayout] of each test class file, read once per file: the service builds a new instance
 * with every snapshot, which it collects again after a PSI, project root, or settings change. Only names, URLs, and
 * paths are held.
 *
 * The classpath holds the source roots that the module's order entries reach, tests included, transitively and with
 * every dependency scope, as the platform and the build tool's import model them; these are the roots of
 * [GlobalSearchScope.moduleRuntimeScope] with tests, which is what the JVM of a test task of that module loads. They are
 * read from the order entries rather than from that scope, because IntelliJ IDEA 2026.3 keeps a module's cached scope
 * after the module is renamed: the scope then misses the module's own files and takes in the files of a module that is
 * later given the old name ([#336](https://github.com/SeongHo5/archunit-lens/issues/336)).
 *
 * The one entry left out is a [DependencyScope.PROVIDED] dependency of a module that the Gradle import created: the
 * import gives that scope to a dependency that is on a source set's compile classpath and not on its runtime classpath,
 * as `compileOnly` and `testCompileOnly` make it, and the Gradle test task does not load it. Maven's `provided` and the
 * IDE's own `Provided` scope are on the test classpath of their builds, so they stay
 * ([#332](https://github.com/SeongHo5/archunit-lens/issues/332)). The import gives the War plugin's `providedCompile`
 * and `providedRuntime` the same scope, although the Gradle test task does load them; the order entry does not tell
 * them from `compileOnly`, and the plugin cannot read the Gradle model, so for those the classpath is too narrow and a
 * rule stays silent where ArchUnit warns (a false negative, taken over the false positive for `compileOnly`).
 */
internal class ModuleClasspaths(private val project: Project) {
    private val sourceRootUrls = ConcurrentHashMap<String, Set<String>>()
    private val widestSourceRootUrls = ConcurrentHashMap<String, Set<String>>()
    private val runnableLayouts = ConcurrentHashMap<String, Optional<SourceRootLayout>>()

    /** The layout of the source root of the file at [fileUrl], the file of a test class, or `null` outside every source root. */
    @RequiresReadLock
    fun layoutOf(fileUrl: String): SourceRootLayout? = runnableLayouts.computeIfAbsent(fileUrl) { url ->
        val file = VirtualFileManager.getInstance().findFileByUrl(url)
        Optional.ofNullable(file?.let { fileContextOf(project, it, packageName = "").layout })
    }.orElse(null)

    @RequiresReadLock
    fun contains(
        module: String,
        sourceRootUrl: String,
    ): Boolean = sourceRootUrl in sourceRootUrls.computeIfAbsent(module) { name -> rootUrls(name) { !it.isCompileOnlyOfGradleModule() } }

    /**
     * Whether the classpath of [module] may hold the source root, which is [contains] or the root of a dependency that the
     * order entry does not tell from `compileOnly`.
     */
    @RequiresReadLock
    fun mayContain(
        module: String,
        sourceRootUrl: String,
    ): Boolean = contains(module, sourceRootUrl) || sourceRootUrl in widestSourceRootUrls.computeIfAbsent(module) { name -> rootUrls(name) { true } }

    private fun rootUrls(
        module: String,
        isOnClasspath: (OrderEntry) -> Boolean,
    ): Set<String> {
        val classpathModule = ModuleManager.getInstance(project).findModuleByName(module) ?: return emptySet()
        return ModuleRootManager.getInstance(classpathModule)
            .orderEntries()
            .recursively()
            .withoutSdk()
            .withoutLibraries()
            .satisfying(isOnClasspath)
            .sources()
            .roots
            .mapTo(HashSet()) { it.url }
    }
}

private const val GRADLE_SYSTEM_ID = "GRADLE"

/** Whether this dependency is `PROVIDED` in a module that the Gradle import created, which no Gradle test classpath holds. */
private fun OrderEntry.isCompileOnlyOfGradleModule(): Boolean = this is ExportableOrderEntry &&
    scope == DependencyScope.PROVIDED &&
    ExternalSystemModulePropertyManager.getInstance(ownerModule).getExternalSystemId() == GRADLE_SYSTEM_ID

/**
 * Whether this path imports the file of [file]: its package scope includes the package, the file is on the
 * classpath of the path's module, and every built-in import option of the scope includes it ([FileContext.isIncludedBy]).
 * A path whose module is not known imports nothing, because the classpath it runs with cannot be proven.
 */
internal fun ExecutionPath.importsFile(
    file: FileContext,
    classpaths: ModuleClasspaths,
): Boolean {
    if (!scope.includes(file.packageName) || !holdsOnClasspath(file, classpaths)) return false
    val importOptions = (scope as? AnalyzeScope.Packages)?.importOptions.orEmpty()
    return importOptions.isEmpty() || file.isIncludedBy(importOptions, classpaths.layoutOf(runnableFileUrl), baseline.archUnit)
}

/**
 * Whether it is proven that this path does not import the file of [file]. It is not proven for a file that [importsFile]
 * does not hold for only because the module, the source root, or the build that runs the test is not known.
 */
internal fun ExecutionPath.leavesOutFile(
    file: FileContext,
    classpaths: ModuleClasspaths,
): Boolean {
    if (!scope.includes(file.packageName)) return true
    val pathModule = module ?: return false
    val root = file.sourceRootUrl ?: return false
    if (!classpaths.mayContain(pathModule, root)) return true
    val importOptions = (scope as? AnalyzeScope.Packages)?.importOptions.orEmpty()
    return file.isLeftOutBy(importOptions, classpaths.layoutOf(runnableFileUrl), baseline.archUnit)
}

/** Whether the source root of [file] is on the classpath of this path's module, whatever the path's scope imports. */
internal fun ExecutionPath.holdsOnClasspath(
    file: FileContext,
    classpaths: ModuleClasspaths,
): Boolean {
    val pathModule = module ?: return false
    val root = file.sourceRootUrl ?: return false
    return classpaths.contains(pathModule, root)
}

/**
 * The classes ArchUnit imports when it checks the inspected file against one rule, for facts about a class other than
 * the inspected one, such as a subclass that `areAssignableFrom` looks for among the imported classes.
 *
 * ArchUnit evaluates a rule once per execution path, on the classes that path imports. A verdict that depends on a
 * second imported class therefore needs one path that imports both files; the union of a rule's package scopes may
 * come from different test classes, and the classpaths of their modules may differ. A subclass that the module of the
 * checked class does not see can still lie on the classpath of a path that imports the checked class
 * ([#333](https://github.com/SeongHo5/archunit-lens/issues/333)), which [includesAlone] answers.
 */
fun interface ImportedClasses {
    /** Whether one path that imports the inspected file is proven to import [aClass] too. */
    fun includes(aClass: PsiClass): Boolean

    /**
     * Whether it is proven that no path that imports the inspected file imports [aClass]. A class for which neither this nor
     * [includes] holds may be imported, such as one that `DoNotIncludeJars` leaves out only when the build puts it in a JAR.
     */
    fun excludes(aClass: PsiClass): Boolean = false

    /**
     * Whether one path that imports the inspected file imports [aClass] too, while its classpath holds no other class of
     * [namesakes], the classes of the same binary name, so that the class the path loads by that name is [aClass].
     * `false` when that cannot be proven, as without execution paths.
     */
    fun includesAlone(
        aClass: PsiClass,
        namesakes: Collection<PsiClass>,
    ): Boolean = false

    companion object {
        /** By package alone: a class whose package [scope] includes. */
        fun byPackage(scope: AnalyzeScope): ImportedClasses = ImportedClasses { aClass ->
            val packageName = (aClass.containingFile as? PsiJavaFile)?.packageName
            packageName != null && scope.includes(packageName)
        }
    }
}
