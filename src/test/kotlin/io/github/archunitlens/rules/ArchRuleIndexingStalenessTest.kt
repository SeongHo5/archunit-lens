package io.github.archunitlens.rules

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.roots.LanguageLevelModuleExtension
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.pom.java.LanguageLevel
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDirectory
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElementFinder
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiPackage
import com.intellij.psi.impl.light.LightPsiClassBuilder
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.indexing.UnindexedFilesScanner
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/**
 * Whether a cached rule file reflects resolution results that change without an edit to any Java file (#199).
 *
 * Question 1: a class added with a library root resolves only once its files are indexed. Every test collects
 * in smart mode after the root change but before the library is indexed, lets the scanner index it, and
 * collects again through [ArchRuleProjectService.discoverySnapshot], the call the Rule Overview refresh makes.
 *
 * Question 2: a declaration in another PSI language, simulated with a [PsiElementFinder] that serves light
 * classes declared in a plain-text file, the way Kotlin light classes are served to Java resolution.
 */
class ArchRuleIndexingStalenessTest : BasePlatformTestCase() {
    private lateinit var foreignFinder: PlainTextDeclarationFinder

    override fun setUp() {
        super.setUp()
        myFixture.addFileToProject("com/tngtech/archunit/junit/ArchTest.java", testData("ArchTest.java"))
    }

    fun testClassLiteralTargetIndexedAfterRootChangeRevivesRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/example/rules/LibraryTargetRules.java", testData("LibraryTargetRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()

        addLibraryIndexedAfter(mapOf(LIBRARY_TARGET to classFile(LIBRARY_TARGET))) {
            assertNull(service.discoverySnapshot().discoveries.single().liveRule)
        }

        val metrics = service.recollect()
        assertEquals(1, metrics.parsedRuleCandidateFiles)
        val rule = service.discoveries().single().liveRule as ClassConventionRule
        assertEquals("com.example.lib.LibraryTarget", (rule.condition as ConditionExpr.BeAssignableTo).qualifiedName)
    }

    fun testEntryPointOwnerIndexedAfterRootChangeRevivesRule() {
        listOf("lang/ArchRule.java", "lang/syntax/elements/GivenClasses.java").forEach { relativePath ->
            myFixture.addFileToProject("com/tngtech/archunit/$relativePath", entryPointData(relativePath))
        }
        myFixture.addFileToProject("com/example/rules/LibraryEntryPointRules.java", testData("LibraryEntryPointRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()

        addLibraryIndexedAfter(mapOf(ARCH_RULE_DEFINITION to classFile(ARCH_RULE_DEFINITION, ::addClassesEntryPoint))) {
            assertNull(service.discoverySnapshot().discoveries.single().liveRule)
        }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("Service", service.discoveries().single().liveRule.requiredSuffix)
    }

    fun testPackagesOfAnchorIndexedAfterRootChangeResolvesAnalyzeScope() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("AnalyzeClasses.java"))
        myFixture.addFileToProject("com/example/rules/LibraryPackagesOfRules.java", testData("LibraryPackagesOfRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()

        addLibraryIndexedAfter(mapOf(LIBRARY_ANCHOR to classFile(LIBRARY_ANCHOR))) {
            assertEquals(AnalyzeScope.Unknown, service.discoverySnapshot().discoveries.single().descriptor.scope)
        }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(1, service.rulesForPackage("com.example.lib").size)
        assertTrue(service.rulesForPackage("com.example.other").isEmpty())
    }

    fun testForeignLanguageDeclarationRenameReparsesJavaRuleFile() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations(FOREIGN_MARKER)
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()
        val rule = service.discoveries().single().liveRule as ClassConventionRule
        assertEquals(FOREIGN_MARKER, (rule.condition as ConditionExpr.BeAssignableTo).qualifiedName)

        declarations.edit { it.replace(FOREIGN_MARKER, "com.example.foreign.RenamedMarker") }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testForeignLanguageDeclarationInNewFileRevivesUnresolvedRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()
        assertNull(service.discoveries().single().liveRule)

        myFixture.addFileToProject("foreign/more-declarations.txt", FOREIGN_MARKER)

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
    }

    /** A declaration that appears through an edit of an existing file in another language moves no Java count (#257). */
    fun testForeignLanguageDeclarationAddedToExistingFileRevivesUnresolvedRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()
        assertNull(service.discoveries().single().liveRule)

        declarations.edit { "$it\n$FOREIGN_MARKER" }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
    }

    fun testForeignLanguageDeclarationRenamedInPlaceRevivesUnresolvedRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()
        assertNull(service.discoveries().single().liveRule)

        declarations.edit { it.replace("com.example.foreign.OtherMarker", FOREIGN_MARKER) }

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
    }

    /** A content change written to disk outside the editor reaches PSI through the reloaded document. */
    fun testForeignLanguageDeclarationAddedByExternalChangeRevivesUnresolvedRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()
        assertNull(service.discoveries().single().liveRule)

        WriteAction.run<Throwable> { VfsUtil.saveText(declarations.virtualFile, "com.example.foreign.OtherMarker\n$FOREIGN_MARKER") }
        PsiDocumentManager.getInstance(project).commitAllDocuments()

        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
    }

    /**
     * A rule revived by a foreign declaration depends on that declaration from then on, so it becomes metadata-only
     * again when the declaration disappears through another edit of the same file.
     */
    fun testForeignLanguageDeclarationThatAppearsAndDisappearsAgainIsFollowed() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()
        assertNull(service.discoveries().single().liveRule)

        declarations.edit { "$it\n$FOREIGN_MARKER" }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

        declarations.edit { it.replace(FOREIGN_MARKER, "com.example.foreign.RenamedMarker") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertNull(service.discoveries().single().liveRule)
    }

    fun testForeignLanguageDeclarationAddedToExistingFileReparsesUnresolvedPackagesOf() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("AnalyzeClasses.java"))
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignPackagesOfRules.java", testData("ForeignPackagesOfRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()
        assertEquals(AnalyzeScope.Unknown, service.discoveries().single().descriptor.scope)

        declarations.edit { "$it\n$FOREIGN_MARKER" }

        // The class now resolves, but a declaration outside Java sources has no Java package, so the scope stays unknown.
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(AnalyzeScope.Unknown, service.discoveries().single().descriptor.scope)
    }

    fun testForeignLanguageDeclarationRevivesEveryRuleFileWaitingForIt() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        myFixture.addFileToProject("com/example/rules/SecondForeignTargetRules.java", testData("SecondForeignTargetRules.java"))
        val service = project.service<ArchRuleProjectService>().settled()
        assertTrue(service.discoveries().all { it.liveRule == null })

        declarations.edit { "$it\n$FOREIGN_MARKER" }

        assertEquals(2, service.recollect().parsedRuleCandidateFiles)
        assertEquals(2, service.discoveries().count { it.liveRule is ClassConventionRule })
    }

    /**
     * The names the unresolved `ForeignMarker` reference can denote (its single-type import, its own package, and
     * `java.lang`) and the names that can shadow `Entity`, found through an on-demand import (its own package and
     * `java.lang`), are looked up only when the global PSI count moved since they were last looked up, once per name
     * and scope however many rule files wait for them, and an edit that declares none of them reparses nothing.
     * A settings change collects again without moving the count.
     */
    fun testForeignEditLooksUpEachRecordedNameOncePerMoveOfTheGlobalCount() {
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        myFixture.addFileToProject("com/example/rules/SecondForeignTargetRules.java", testData("SecondForeignTargetRules.java"))
        addShadowRules()
        val service = project.service<ArchRuleProjectService>().settled()
        assertEquals(1, service.discoveries().count { it.liveRule != null })
        // The graph searches the index for @AnalyzeClasses again after a settings change; only the recorded names count.
        fun recordedNameLookups() = foreignFinder.lookups.filter { it.endsWith(".ForeignMarker") || it.endsWith(".Entity") }.sorted()

        foreignFinder.lookups.clear()
        assertEquals(0, service.recollectWithChangedSettings().parsedRuleCandidateFiles)
        assertEquals("nothing moved", emptyList<String>(), recordedNameLookups())

        declarations.edit { "$it\ncom.example.foreign.UnrelatedMarker" }
        foreignFinder.lookups.clear()
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
        assertEquals(1, service.discoveries().count { it.liveRule != null })
        assertEquals(
            "only the global count moved",
            listOf(FOREIGN_MARKER, "com.example.rules.ForeignMarker", "java.lang.ForeignMarker", "com.example.rules.Entity", "java.lang.Entity").sorted(),
            recordedNameLookups(),
        )

        foreignFinder.lookups.clear()
        assertEquals(0, service.recollectWithChangedSettings().parsedRuleCandidateFiles)
        assertEquals("the same count again", emptyList<String>(), recordedNameLookups())
    }

    /** The names are looked up in the rule file's resolve scope: production code does not see a test source root. */
    fun testForeignLanguageDeclarationOutsideTheResolveScopeDoesNotReviveRule() {
        myFixture.addArchUnitEntryPointDeclarations()
        val testRoot = myFixture.tempDirFixture.findOrCreateDir("foreign-tests")
        PsiTestUtil.addSourceRoot(module, testRoot, true)
        try {
            val declarations = addForeignDeclarations("com.example.foreign.OtherMarker", directory = "foreign-tests")
            myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
            val service = project.service<ArchRuleProjectService>().settled()
            assertNull(service.discoveries().single().liveRule)

            declarations.edit { "$it\n$FOREIGN_MARKER" }

            assertNotNull("the declaration exists in the project", findClass(FOREIGN_MARKER))
            assertEquals(0, service.recollect().parsedRuleCandidateFiles)
            assertNull(service.discoveries().single().liveRule)
        } finally {
            PsiTestUtil.removeSourceRoot(module, testRoot)
        }
    }

    /**
     * The names that can shadow a class found through an on-demand import are looked up in the rule file's resolve
     * scope, as its resolution was: a class with such a name in a test source root, which production code does not
     * see, reparses nothing however often Java changes, and one that appears inside the scope still does.
     */
    fun testShadowingNameOutsideTheResolveScopeReparsesNothing() {
        myFixture.addArchUnitEntryPointDeclarations()
        val testRoot = myFixture.tempDirFixture.findOrCreateDir("shadow-tests")
        PsiTestUtil.addSourceRoot(module, testRoot, true)
        try {
            myFixture.addFileToProject("shadow-tests/com/example/rules/Entity.java", "package com.example.rules;\npublic class Entity {}")
            addShadowRules()
            val service = project.service<ArchRuleProjectService>().settled()
            assertEquals("com.example.model.Entity", service.assignableTarget())

            myFixture.addFileToProject("com/example/other/Unrelated.java", "package com.example.other;\npublic class Unrelated {}")
            assertEquals(0, service.recollect().parsedRuleCandidateFiles)
            myFixture.addFileToProject("com/example/other/SecondUnrelated.java", "package com.example.other;\npublic class SecondUnrelated {}")
            assertEquals(0, service.recollect().parsedRuleCandidateFiles)

            myFixture.addFileToProject("com/example/rules/Entity.java", "package com.example.rules;\npublic class Entity {}")
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertEquals("com.example.rules.Entity", service.assignableTarget())
        } finally {
            PsiTestUtil.removeSourceRoot(module, testRoot)
        }
    }

    /**
     * After a Java change the shadowing names are looked up and the global PSI count is stamped along with the Java
     * count, so revalidating at the same counts again returns the same dependencies without a lookup. The finder does
     * not see such a repeat, because `JavaPsiFacadeImpl` caches `findClass` until the next PSI change; the identity
     * does, because only the branches that look nothing up return the receiver.
     */
    fun testJavaChangeStampsTheGlobalCountWithTheShadowingNameLookup() {
        myFixture.addArchUnitEntryPointDeclarations()
        addShadowRules()
        val ruleFile = myFixture.findFileInTempDir("com/example/rules/ForeignShadowRules.java")
        val psiManager = PsiManager.getInstance(project)
        val parsed = ArchRuleFileDependencies.collect(
            psiManager.findFile(ruleFile) as PsiJavaFile,
            ArchRuleSourceFinder.findInFile(psiManager.findFile(ruleFile) as PsiJavaFile),
            ArchRuleFileEnvironment.capture(project),
        )

        myFixture.addFileToProject("com/example/other/Unrelated.java", "package com.example.other;\npublic class Unrelated {}")
        val environment = ArchRuleFileEnvironment.capture(project)
        val afterJavaChange = requireNotNull(parsed.revalidate(psiManager, environment, ClassPresenceLookups(project)))
        assertNotSame("restamped after the lookup", parsed, afterJavaChange)

        assertSame("no count moved since", afterJavaChange, afterJavaChange.revalidate(psiManager, environment, ClassPresenceLookups(project)))
    }

    /** The owner of a static import that did not resolve is waited for like any other unresolved name. */
    fun testForeignStaticImportOwnerReparsesRuleFile() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject(
            "com/example/rules/ForeignTargetRules.java",
            testData("ForeignTargetRules.java")
                .replace("import com.example.foreign.ForeignMarker;", "import static com.example.foreign.ForeignOwner.*;")
                .replace("beAssignableTo(ForeignMarker.class)", "beAssignableTo(Object.class)"),
        )
        assertForeignDeclarationReparsesRuleFile(declarations, "com.example.foreign.ForeignOwner")
    }

    /**
     * A qualified type name whose qualifier did not resolve: once the qualifier's class appears, the name can denote a
     * member type it inherits, though no class is named after the qualified name itself.
     */
    fun testForeignQualifierOfQualifiedTypeNameReparsesRuleFile() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject(
            "com/example/rules/ForeignTargetRules.java",
            testData("ForeignTargetRules.java")
                .replace("import com.example.foreign.ForeignMarker;", "import com.example.foreign.ForeignOuter;")
                .replace("beAssignableTo(ForeignMarker.class)", "beAssignableTo(ForeignOuter.Nested.class)"),
        )
        assertForeignDeclarationReparsesRuleFile(declarations, "com.example.foreign.ForeignOuter")
    }

    /** A binary type name in a string argument that names no class yet. */
    fun testForeignBinaryNameArgumentReparsesRuleFile() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject(
            "com/example/rules/ForeignTargetRules.java",
            testData("ForeignTargetRules.java")
                .replace("import com.example.foreign.ForeignMarker;\n", "")
                .replace("beAssignableTo(ForeignMarker.class)", "beAssignableTo(\"$FOREIGN_MARKER\")"),
        )
        assertForeignDeclarationReparsesRuleFile(declarations, FOREIGN_MARKER)
    }

    /** The qualifier of a qualified value that did not resolve is itself a value reference of the initializer. */
    fun testForeignQualifierOfQualifiedValueReparsesRuleFile() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject(
            "com/example/rules/ForeignConstantRules.java",
            """
                package com.example.rules;

                import com.example.foreign.Constants;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ForeignConstantRules {
                    @ArchTest
                    static final ArchRule in_constant_package = classes().that().areNotEnums()
                            .should().resideInAPackage(Constants.PKG);
                }
            """.trimIndent(),
        )
        assertForeignDeclarationReparsesRuleFile(declarations, "com.example.foreign.Constants")
    }

    private fun assertForeignDeclarationReparsesRuleFile(
        declarations: PsiFile,
        qualifiedName: String,
    ) {
        val service = project.service<ArchRuleProjectService>().settled()
        assertEquals(1, service.discoveries().size)

        declarations.edit { "$it\ncom.example.foreign.UnrelatedMarker" }
        assertEquals("an unrelated foreign declaration", 0, service.recollect().parsedRuleCandidateFiles)

        declarations.edit { "$it\n$qualifiedName" }
        assertNotNull(findClass(qualifiedName))
        assertEquals("the awaited foreign declaration", 1, service.recollect().parsedRuleCandidateFiles)
    }

    /**
     * A module import makes every package of a module visible on demand, so the names a simple name can denote are not
     * listed and the rule file follows every PSI change: an unrelated foreign edit reparses it too.
     */
    fun testRuleFileWithModuleImportRevivesOnForeignDeclaration() {
        val original = ModuleRootManager.getInstance(module).getModuleExtension(LanguageLevelModuleExtension::class.java).languageLevel
        setModuleLanguageLevel(LanguageLevel.JDK_25)
        try {
            myFixture.addArchUnitEntryPointDeclarations()
            val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
            myFixture.addFileToProject(
                "com/example/rules/ForeignTargetRules.java",
                testData("ForeignTargetRules.java").replace("import com.example.foreign.ForeignMarker;", "import module java.base;\nimport com.example.foreign.ForeignMarker;"),
            )
            val service = project.service<ArchRuleProjectService>().settled()
            assertNull(service.discoveries().single().liveRule)

            declarations.edit { "$it\ncom.example.foreign.UnrelatedMarker" }
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertNull(service.discoveries().single().liveRule)

            declarations.edit { "$it\n$FOREIGN_MARKER" }
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
        } finally {
            setModuleLanguageLevel(original)
        }
    }

    /**
     * A class found through an on-demand import is shadowed by a class with the same simple name that appears in the
     * rule file's own package, here through an edit of an existing foreign file.
     */
    fun testForeignLanguageDeclarationThatShadowsOnDemandImportReparsesRuleFile() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker", directory = "com/example/rules")
        addShadowRules()
        val service = project.service<ArchRuleProjectService>().settled()
        assertEquals("com.example.model.Entity", service.assignableTarget())

        declarations.edit { "$it\ncom.example.foreign.UnrelatedMarker" }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)

        declarations.edit { "$it\ncom.example.rules.Entity" }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals("com.example.rules.Entity", service.assignableTarget())
    }

    /** With a module import the shadowing names are not listed, so the rule file follows every PSI change. */
    fun testRuleFileWithModuleImportAndOnDemandImportFollowsEveryPsiChange() {
        val original = ModuleRootManager.getInstance(module).getModuleExtension(LanguageLevelModuleExtension::class.java).languageLevel
        setModuleLanguageLevel(LanguageLevel.JDK_25)
        try {
            myFixture.addArchUnitEntryPointDeclarations()
            val declarations = addForeignDeclarations("com.example.foreign.OtherMarker", directory = "com/example/rules")
            addShadowRules(moduleImport = true)
            val service = project.service<ArchRuleProjectService>().settled()
            assertEquals("com.example.model.Entity", service.assignableTarget())

            declarations.edit { "$it\ncom.example.foreign.UnrelatedMarker" }
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)

            declarations.edit { "$it\ncom.example.rules.Entity" }
            assertEquals(1, service.recollect().parsedRuleCandidateFiles)
            assertEquals("com.example.rules.Entity", service.assignableTarget())
        } finally {
            setModuleLanguageLevel(original)
        }
    }

    private fun addShadowRules(moduleImport: Boolean = false) {
        // The rule class carries @AnalyzeClasses; declared, its name is no unresolved name that a Java change could resolve.
        myFixture.addFileToProject(
            "com/tngtech/archunit/junit/AnalyzeClasses.java",
            "package com.tngtech.archunit.junit;\npublic @interface AnalyzeClasses { String[] packages() default {}; }",
        )
        myFixture.addFileToProject("com/example/model/Entity.java", "package com.example.model;\npublic class Entity {}")
        val source = testData("ForeignShadowRules.java")
        myFixture.addFileToProject(
            "com/example/rules/ForeignShadowRules.java",
            if (moduleImport) source.replace("import com.example.model.*;", "import module java.base;\nimport com.example.model.*;") else source,
        )
    }

    private fun ArchRuleProjectService.assignableTarget(): String {
        val rule = discoveries().single { it.ruleName == "assignable_to_entity" }.liveRule as ClassConventionRule
        return (rule.condition as ConditionExpr.BeAssignableTo).qualifiedName
    }

    /** The execution graph reads a class again when the supertype that did not resolve appears in a foreign file. */
    fun testExecutionGraphRereadsClassWhoseSupertypeAppearsInForeignFile() {
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        val subclass = myFixture.addFileToProject(
            "com/example/rules/ForeignSubclass.java",
            "package com.example.rules;\nimport com.example.foreign.ForeignBase;\nclass ForeignSubclass extends ForeignBase {}",
        )
        val ref = ClassRef(FOREIGN_SUBCLASS, subclass.virtualFile.url)
        val scope = GlobalSearchScope.allScope(project)
        val before = ArchRuleFileEnvironment.capture(project)
        val cached = CachedClassFacts.read(ref, project, before, scope)
        assertNull(cached.facts!!.superclass)
        assertSame(cached, cached.revalidated(project, before, ClassPresenceLookups(project)))

        declarations.edit { "$it\ncom.example.foreign.ForeignBase" }

        val after = ArchRuleFileEnvironment.capture(project)
        assertFalse("no Java change", before.javaDeclarationsMayDifferFrom(after))
        assertNull(cached.revalidated(project, after, ClassPresenceLookups(project)))
        assertEquals("com.example.foreign.ForeignBase", CachedClassFacts.read(ref, project, after, scope).facts!!.superclass?.binaryName)
    }

    /**
     * A class that is not declared in its file is looked up again when a foreign declaration adds it to that file
     * without a Java change. A Java class of the same binary name elsewhere is another class and does not count.
     */
    fun testExecutionGraphLooksUpMissingClassAgainWhenForeignFileDeclaresIt() {
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignSubclass.java", "package com.example.rules;\nclass ForeignSubclass {}")
        val ref = ClassRef(FOREIGN_SUBCLASS, declarations.virtualFile.url)
        val scope = GlobalSearchScope.allScope(project)
        val before = ArchRuleFileEnvironment.capture(project)
        val cached = CachedClassFacts.read(ref, project, before, scope)
        assertNull("the foreign file does not declare the class yet", cached.facts)
        assertSame(cached, cached.revalidated(project, before, ClassPresenceLookups(project)))

        declarations.edit { "$it\n$FOREIGN_SUBCLASS" }

        val after = ArchRuleFileEnvironment.capture(project)
        assertFalse("no Java change", before.javaDeclarationsMayDifferFrom(after))
        assertNull(cached.revalidated(project, after, ClassPresenceLookups(project)))
        assertNotNull(CachedClassFacts.read(ref, project, after, scope).facts)
    }

    /** The inspection sees a rule revived by a foreign declaration without a Java edit. */
    fun testInspectionReportsRuleRevivedByForeignDeclaration() {
        myFixture.addArchUnitEntryPointDeclarations()
        val declarations = addForeignDeclarations("com.example.foreign.OtherMarker")
        myFixture.addFileToProject("com/example/rules/ForeignTargetRules.java", testData("ForeignTargetRules.java"))
        project.service<ArchRuleProjectService>().settled()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.configureByText("Plain.java", "package com.example.work;\nclass Plain {}\n")
        assertTrue(warnings().isEmpty())

        declarations.edit { "$it\n$FOREIGN_MARKER" }

        assertEquals(1, warnings().size)
    }

    /**
     * Collects again after a change that moves only the global PSI count: a content edit of a plain-text file, which
     * changes no Java PSI and no VFS structure. The file is created before the first collection, so its creation is
     * not that change. The first collection of a test JVM can overlap a Java PSI change of the fixture setup; without
     * this, the next collection parses every rule file again whatever the change under test does, and a test that
     * expects a reparse passes when it runs first.
     */
    private fun ArchRuleProjectService.settled(): ArchRuleProjectService {
        val settleFile = myFixture.addFileToProject("settle/settle.txt", "settle")
        discoverySnapshot()
        settleFile.edit { "$it\nsettled" }
        discoverySnapshot()
        return this
    }

    private fun warnings() = myFixture.checkedHighlighting().filter { it.severity == HighlightSeverity.WARNING }

    /**
     * Adds a library whose classes stay unindexed while [whileUnindexed] collects in smart mode, then lets a
     * scanning pass index them. The scanner's test mode stands in for the window between a root change and
     * the end of the indexing it starts; no Java file or project root changes after [whileUnindexed].
     */
    private fun addLibraryIndexedAfter(
        classes: Map<String, ByteArray>,
        whileUnindexed: () -> Unit,
    ) {
        val directory = FileUtil.createTempDirectory("archunitlens-indexing-staleness", null, true).toPath()
        writeJar(directory.resolve(LIBRARY_JAR), classes)
        VfsRootAccess.allowRootAccess(testRootDisposable, directory.toString())
        val previousMode = UnindexedFilesScanner.ourTestMode
        UnindexedFilesScanner.ourTestMode = UnindexedFilesScanner.TestMode.PUSHING
        try {
            PsiTestUtil.addLibrary(testRootDisposable, module, "indexing-staleness", directory.toString(), LIBRARY_JAR)
            IndexingTestUtil.waitUntilIndexesAreReady(project)
        } finally {
            UnindexedFilesScanner.ourTestMode = previousMode
        }
        val firstClass = classes.keys.first().replace('/', '.')
        assertNull("$firstClass must not resolve before it is indexed", findClass(firstClass))
        assertFalse(DumbService.isDumb(project))
        whileUnindexed()

        UnindexedFilesScanner(project, "index the library added by ${javaClass.simpleName}").queue()
        IndexingTestUtil.waitUntilIndexesAreReady(project)
        assertNotNull("$firstClass must resolve after indexing", findClass(firstClass))
    }

    private fun findClass(qualifiedName: String): PsiClass? = JavaPsiFacade.getInstance(project).findClass(qualifiedName, GlobalSearchScope.allScope(project))

    private fun addForeignDeclarations(
        vararg qualifiedNames: String,
        directory: String = "foreign",
    ): PsiFile {
        val declarations = myFixture.addFileToProject("$directory/declarations.txt", qualifiedNames.joinToString("\n"))
        val finder = PlainTextDeclarationFinder(declarations.containingDirectory)
        PsiElementFinder.EP.getPoint(project).registerExtension(finder, testRootDisposable)
        foreignFinder = finder
        return declarations
    }

    private fun PsiFile.edit(transform: (String) -> String) {
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(this) ?: error("Expected document for $name")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(transform(document.text))
            documentManager.commitDocument(document)
        }
    }

    /** Collects again through a settings change, which moves no PSI count. */
    private fun ArchRuleProjectService.recollectWithChangedSettings(): ArchRuleScanMetrics {
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        state.excludedPathFragments = "$original,unrelated-${state.excludedPathFragments.length}"
        try {
            return recollect()
        } finally {
            state.excludedPathFragments = original
        }
    }

    private fun setModuleLanguageLevel(level: LanguageLevel?) {
        ModuleRootModificationUtil.updateModel(module) {
            it.getModuleExtension(LanguageLevelModuleExtension::class.java).languageLevel = level
        }
    }

    /** Runs discovery and asserts that it collected again instead of returning the previous snapshot. */
    private fun ArchRuleProjectService.recollect(): ArchRuleScanMetrics {
        val previous = scanMetrics()
        return discoverySnapshot().scanMetrics.also { assertNotSame("Expected a new discovery collection", previous, it) }
    }

    private fun testData(fileName: String): String = Path.of("src/test/testData/indexingStaleness", fileName).toFile().readText()

    private fun entryPointData(relativePath: String): String = Path.of("src/test/testData/archunitEntryPoints", relativePath).toFile().readText()

    /**
     * Serves a light class for every qualified name listed in a `.txt` file of [declarations]. Like a Kotlin
     * light class, the class is declared outside Java sources and class files, so its changes do not move the
     * Java PSI count.
     */
    private class PlainTextDeclarationFinder(declarations: PsiDirectory) : PsiElementFinder() {
        private val directory = declarations.virtualFile
        private val psiManager = declarations.manager

        /** The qualified names looked up, once per `findClass` or `findClasses` call. */
        val lookups: MutableList<String> = Collections.synchronizedList(ArrayList())

        override fun findClass(
            qualifiedName: String,
            scope: GlobalSearchScope,
        ): PsiClass? {
            lookups += qualifiedName
            return declared(qualifiedName, scope).firstOrNull()
        }

        override fun findClasses(
            qualifiedName: String,
            scope: GlobalSearchScope,
        ): Array<PsiClass> {
            lookups += qualifiedName
            return declared(qualifiedName, scope)
        }

        override fun getClasses(
            psiPackage: PsiPackage,
            scope: GlobalSearchScope,
        ): Array<PsiClass> {
            if (!directory.isValid) return PsiClass.EMPTY_ARRAY
            val prefix = "${psiPackage.qualifiedName}."
            return directory.children
                .filter { it.extension == "txt" }
                .mapNotNull(psiManager::findFile)
                .filter { scope.contains(it.virtualFile) }
                .flatMap { file ->
                    file.text.lineSequence().map(String::trim)
                        .filter { it.startsWith(prefix) && '.' !in it.removePrefix(prefix) }
                        .map { ForeignLightClass(file, it) }
                        .toList()
                }.toTypedArray()
        }

        private fun declared(
            qualifiedName: String,
            scope: GlobalSearchScope,
        ): Array<PsiClass> {
            if (!directory.isValid) return PsiClass.EMPTY_ARRAY
            return directory.children
                .filter { it.extension == "txt" }
                .mapNotNull(psiManager::findFile)
                .filter { file -> scope.contains(file.virtualFile) && file.text.lineSequence().any { it.trim() == qualifiedName } }
                .map { ForeignLightClass(it, qualifiedName) }
                .toTypedArray()
        }
    }

    private class ForeignLightClass(
        private val declaringFile: PsiFile,
        private val fqName: String,
    ) : LightPsiClassBuilder(declaringFile, fqName.substringAfterLast('.')) {
        override fun getQualifiedName(): String = fqName

        override fun getContainingFile(): PsiFile = declaringFile
    }

    private companion object {
        const val LIBRARY_JAR = "indexing-staleness.jar"
        const val LIBRARY_TARGET = "com/example/lib/LibraryTarget"
        const val LIBRARY_ANCHOR = "com/example/lib/LibraryAnchor"
        const val ARCH_RULE_DEFINITION = "com/tngtech/archunit/lang/syntax/ArchRuleDefinition"
        const val FOREIGN_MARKER = "com.example.foreign.ForeignMarker"
        const val FOREIGN_SUBCLASS = "com.example.rules.ForeignSubclass"

        fun classFile(
            internalName: String,
            members: (ClassWriter) -> Unit = {},
        ): ByteArray {
            val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
            writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null)
            members(writer)
            writer.visitEnd()
            return writer.toByteArray()
        }

        fun addClassesEntryPoint(writer: ClassWriter) {
            val method = writer.visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
                "classes",
                "()Lcom/tngtech/archunit/lang/syntax/elements/GivenClasses;",
                null,
                null,
            )
            method.visitCode()
            method.visitInsn(Opcodes.ACONST_NULL)
            method.visitInsn(Opcodes.ARETURN)
            method.visitMaxs(0, 0)
            method.visitEnd()
        }

        fun writeJar(
            jar: Path,
            classes: Map<String, ByteArray>,
        ) {
            JarOutputStream(Files.newOutputStream(jar)).use { output ->
                classes.forEach { (internalName, bytes) ->
                    output.putNextEntry(JarEntry("$internalName.class"))
                    output.write(bytes)
                    output.closeEntry()
                }
            }
        }
    }
}
