package io.github.archunitlens.testing

import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.externalSystem.ExternalSystemModulePropertyManager
import com.intellij.openapi.externalSystem.model.ProjectSystemId
import com.intellij.openapi.module.Module
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.DependencyScope
import com.intellij.openapi.roots.ModuleOrderEntry
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.VfsTestUtil
import org.jetbrains.jps.model.java.JavaSourceRootType
import java.nio.file.Path

/**
 * The modules of [MultiModuleProjectDescriptor], each with a production root `<name>_src` and a test root `<name>_test`
 * in the temp file system, and the module dependencies it starts with: a rule module [A] that depends on [C], an
 * unrelated module [B], and the Gradle shape of one module per source set, [APP_TEST] depending on [APP_MAIN]. Every
 * module except [ARCHUNIT] depends on [ARCHUNIT], which holds the ArchUnit stubs.
 */
enum class FixtureModule(
    val moduleName: String,
    internal val dependencies: List<String>,
) {
    ARCHUNIT("archunit", emptyList()),
    C("c", listOf("archunit")),
    B("b", listOf("archunit")),
    A("a", listOf("archunit", "c")),
    APP_MAIN("app.main", listOf("archunit")),
    APP_TEST("app.test", listOf("archunit", "app.main")),
    ;

    fun module(project: Project): Module = checkNotNull(ModuleManager.getInstance(project).findModuleByName(moduleName)) {
        "Module $moduleName is missing; is the test using MultiModuleProjectDescriptor?"
    }

    /** The production source root, or with [test] the test source root, of this module. */
    fun root(
        project: Project,
        test: Boolean = false,
    ): VirtualFile {
        val type = if (test) JavaSourceRootType.TEST_SOURCE else JavaSourceRootType.SOURCE
        return ModuleRootManager.getInstance(module(project)).getSourceRoots(type).single()
    }
}

/**
 * A light project with the real modules of [FixtureModule] next to the fixture's own module, built as the platform's
 * multi-module light descriptors build theirs. Its own instance keeps the project apart from the light project of other
 * test classes. Tests that change a dependency, a root, or a compiler output restore it; [cleanMultiModuleFiles]
 * removes the files a test added, which the light fixture removes only from its own source root.
 */
object MultiModuleProjectDescriptor : LightProjectDescriptor() {
    override fun setUpProject(
        project: Project,
        handler: SetupHandler,
    ) {
        super.setUpProject(project, handler)
        val modules = FixtureModule.entries.associateWith { entry ->
            createModule(project, Path.of(FileUtil.getTempDirectory(), "${entry.moduleName}.iml"))
        }
        WriteAction.run<RuntimeException> {
            modules.forEach { (entry, module) ->
                val production = createSourceRoot(module, "${entry.moduleName}_src")
                val test = createSourceRoot(module, "${entry.moduleName}_test")
                ModuleRootModificationUtil.updateModel(module) { model ->
                    model.addContentEntry(production).addSourceFolder(production, JavaSourceRootType.SOURCE)
                    model.addContentEntry(test).addSourceFolder(test, JavaSourceRootType.TEST_SOURCE)
                }
            }
            modules.forEach { (entry, module) ->
                entry.dependencies.forEach { name ->
                    ModuleRootModificationUtil.addDependency(module, modules.getValue(FixtureModule.entries.single { it.moduleName == name }))
                }
            }
        }
        IndexingTestUtil.waitUntilIndexesAreReady(project)
    }
}

/** Adds [text] as [relativePath] under the production root, or with [test] the test root, of [module]. */
fun Project.addModuleFile(
    module: FixtureModule,
    relativePath: String,
    text: String,
    test: Boolean = false,
): VirtualFile = VfsTestUtil.createFile(module.root(this, test), relativePath, text)

/** Removes every file the test added under the roots of [FixtureModule]. */
fun Project.cleanMultiModuleFiles() {
    WriteAction.run<RuntimeException> {
        FixtureModule.entries.flatMap { listOf(it.root(this, test = false), it.root(this, test = true)) }
            .flatMap { it.children.toList() }
            .forEach { it.delete(this) }
    }
}

/** Adds a dependency of [module] on [dependency] with [scope], runs [action], and removes the dependency again. */
fun <T> Project.withModuleDependency(
    module: FixtureModule,
    dependency: FixtureModule,
    scope: DependencyScope = DependencyScope.COMPILE,
    action: () -> T,
): T {
    val dependent = module.module(this)
    check(dependency.moduleName !in module.dependencies) { "${module.moduleName} already depends on ${dependency.moduleName}" }
    ModuleRootModificationUtil.addDependency(dependent, dependency.module(this), scope, false)
    try {
        return action()
    } finally {
        ModuleRootModificationUtil.updateModel(dependent) { model ->
            model.orderEntries
                .filterIsInstance<ModuleOrderEntry>()
                .filter { it.moduleName == dependency.moduleName }
                .forEach(model::removeOrderEntry)
        }
    }
}

/**
 * Marks [module] as created by the import of the external build system [systemId] (`GRADLE`, `Maven`), as the import
 * of such a project does, runs [action], and removes the mark again.
 */
fun <T> Project.withExternalSystem(
    module: FixtureModule,
    systemId: String,
    action: () -> T,
): T {
    val manager = ExternalSystemModulePropertyManager.getInstance(module.module(this))
    check(manager.getExternalSystemId() == null) { "${module.moduleName} already belongs to ${manager.getExternalSystemId()}" }
    manager.setExternalId(ProjectSystemId(systemId))
    try {
        return action()
    } finally {
        manager.unlinkExternalOptions()
    }
}

/** Renames each module in turn, one committed model per rename, since a model checks a new name against the project. */
fun Project.renameModules(vararg renames: Pair<Module, String>) {
    renames.forEach { (module, name) ->
        WriteAction.run<RuntimeException> {
            val model = ModuleManager.getInstance(this).getModifiableModel()
            model.renameModule(module, name)
            model.commit()
        }
    }
    IndexingTestUtil.waitUntilIndexesAreReady(this)
}

/** Adds to the archunit module the ArchUnit and `java.lang.annotation` stubs that rule classes and test classes need. */
fun Project.addArchUnitStubs() {
    ARCHUNIT_STUBS.forEach { (path, source) -> addModuleFile(FixtureModule.ARCHUNIT, path, Path.of(source).toFile().readText()) }
    addModuleFile(FixtureModule.ARCHUNIT, "com/tngtech/archunit/lang/syntax/elements/GivenClasses.java", GIVEN_CLASSES)
}

/** `classes().should()` with the two class kind conditions the fixtures use. */
private val GIVEN_CLASSES = """
    package com.tngtech.archunit.lang.syntax.elements;

    import com.tngtech.archunit.lang.ArchRule;

    public interface GivenClasses {
        GivenClasses should();
        ArchRule beInterfaces();
        ArchRule notBeInterfaces();
    }
""".trimIndent()

private val ARCHUNIT_STUBS = listOf(
    "com/tngtech/archunit/lang/ArchRule.java" to "src/test/testData/archunitEntryPoints/lang/ArchRule.java",
    "com/tngtech/archunit/lang/syntax/ArchRuleDefinition.java" to "src/test/testData/archunitEntryPoints/lang/syntax/ArchRuleDefinition.java",
    "com/tngtech/archunit/junit/AnalyzeClasses.java" to "src/test/testData/executionScope/stubs/AnalyzeClasses.java",
    "com/tngtech/archunit/junit/ArchTest.java" to "src/test/testData/executionScope/stubs/ArchTest.java",
    "java/lang/annotation/Retention.java" to "src/test/testData/executionScope/stubs/Retention.java",
    "java/lang/annotation/RetentionPolicy.java" to "src/test/testData/executionScope/stubs/RetentionPolicy.java",
)
