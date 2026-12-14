package io.github.archunitlens.rules

import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.util.concurrency.annotations.RequiresReadLock
import java.util.concurrent.ConcurrentHashMap

/**
 * What decides whether an execution path imports a file, read once per file by [fileContextOf]: its package and the
 * innermost source root it lies in (`null` outside every source root, where nothing is compiled). It holds strings
 * only, so it can be kept and compared.
 */
internal data class FileContext(
    val packageName: String,
    val sourceRootUrl: String?,
)

/** The [FileContext] of [file], whose package is [packageName]. */
@RequiresReadLock
internal fun fileContextOf(
    project: Project,
    file: VirtualFile,
    packageName: String,
): FileContext = FileContext(
    packageName = packageName,
    sourceRootUrl = ProjectFileIndex.getInstance(project).getSourceRootForFile(file)?.url,
)

/**
 * Which source roots are on the test runtime classpath of which module, answered once per pair for the life of one scan
 * snapshot: the service builds a new instance with every snapshot, which it collects again after a PSI, project root, or
 * settings change. Only names and URLs are held.
 *
 * The classpath is [GlobalSearchScope.moduleRuntimeScope] with tests: every dependency of every scope, transitively,
 * as the platform and the build tool's import model it, which is what the JVM of a test task of that module loads.
 */
internal class ModuleClasspaths(private val project: Project) {
    private val answers = ConcurrentHashMap<Pair<String, String>, Boolean>()

    @RequiresReadLock
    fun contains(
        module: String,
        sourceRootUrl: String,
    ): Boolean = answers.computeIfAbsent(module to sourceRootUrl) {
        val classpathModule = ModuleManager.getInstance(project).findModuleByName(module) ?: return@computeIfAbsent false
        val root = VirtualFileManager.getInstance().findFileByUrl(sourceRootUrl) ?: return@computeIfAbsent false
        GlobalSearchScope.moduleRuntimeScope(classpathModule, true).contains(root)
    }
}

/**
 * Whether this path imports the file of [file]: its package scope includes the package, and the file is on the
 * classpath of the path's module. A path whose module is not known imports nothing, because the classpath it runs with
 * cannot be proven.
 */
internal fun ExecutionPath.importsFile(
    file: FileContext,
    classpaths: ModuleClasspaths,
): Boolean {
    val pathModule = module ?: return false
    val root = file.sourceRootUrl ?: return false
    return scope.includes(file.packageName) && classpaths.contains(pathModule, root)
}

/**
 * The classes ArchUnit imports when it checks the inspected file against one rule, for facts about a class other than
 * the inspected one, such as a subclass that `areAssignableFrom` looks for among the imported classes.
 *
 * ArchUnit evaluates a rule once per execution path, on the classes that path imports. A verdict that depends on a
 * second imported class therefore needs one path that imports both files; the union of a rule's package scopes may
 * come from different test classes. The module side of this check cannot decide a verdict yet: `areAssignableFrom`
 * looks the named subclass up from the module of the checked class, so a subclass it finds lies in that module and is
 * on every classpath that holds the checked class ([#333](https://github.com/SeongHo5/archunit-lens/issues/333)).
 */
fun interface ImportedClasses {
    fun includes(aClass: PsiClass): Boolean

    companion object {
        /** By package alone: a class whose package [scope] includes. */
        fun byPackage(scope: AnalyzeScope): ImportedClasses = ImportedClasses { aClass ->
            val packageName = (aClass.containingFile as? PsiJavaFile)?.packageName
            packageName != null && scope.includes(packageName)
        }
    }
}
