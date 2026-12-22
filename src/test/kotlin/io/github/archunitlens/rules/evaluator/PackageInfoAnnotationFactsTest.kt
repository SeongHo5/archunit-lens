package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.SmartPointerManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import java.nio.file.Path

private const val PACKAGE = "com.example.decl"

/**
 * Issue #263: the annotations of an annotated package declaration are the class annotations of the `package-info`
 * class, with retention, `@Target`, and repeatable containers handled as for any other declaration.
 */
class PackageInfoAnnotationFactsTest : BasePlatformTestCase() {
    override fun getTestDataPath(): String = Path.of("src/test/testData").toAbsolutePath().toString()

    override fun setUp() {
        super.setUp()
        listOf("Retention", "RetentionPolicy").forEach {
            myFixture.copyFileToProject("javaSources/annotationRetention/$it.java", "src/java/lang/annotation/$it.java")
        }
        listOf("Target", "ElementType", "Repeatable").forEach {
            myFixture.copyFileToProject("javaSources/declarationAnnotations/$it.java", "src/java/lang/annotation/$it.java")
        }
        myFixture.copyFileToProject("javaSources/declarationAnnotations/Annotations.java", "src/com/example/decl/Annotations.java")
        myFixture.addFileToProject(
            "src/com/example/decl/PackageOnly.java",
            """
            package com.example.decl;

            import java.lang.annotation.ElementType;
            import java.lang.annotation.Target;

            @Target(ElementType.PACKAGE) @interface PackageOnly {}
            @Target(ElementType.PACKAGE) @com.example.decl.Marker @interface MetaPackageOnly {}
            """.trimIndent(),
        )
    }

    fun testRetentionAndTargetDecideTheAnnotationsOfPackageInfo() {
        assertFacts("SourceOnly", expected = false)
        assertFacts("ClassKept", expected = true)
        assertFacts("RuntimeKept", expected = true)
        assertFacts("DefaultKept", expected = true)
        assertFacts("PackageOnly", expected = true)
        assertFacts("UnknownRetention", expected = null)
        // javac rejects these on a package, so they stay unknown instead of becoming type annotations.
        assertFacts("DeclarationOnly", expected = null)
        assertFacts("TypeUseOnly", expected = null)
    }

    fun testRepeatedPackageAnnotationIsStoredAsItsContainer() {
        assertFacts("Foo", expected = false, count = 2)
        assertFacts("Foo", expected = true, count = 2, queried = "Foos")
        assertFacts("Foo", expected = true)
        assertFacts("Foo", expected = false, queried = "Foos")
    }

    fun testUnresolvedPackageAnnotationIsUnknownOnlyForItsSimpleName() {
        assertFacts("Missing", expected = null)
        assertFacts("Missing", expected = false, queried = "Marker")
    }

    fun testMetaAnnotationsOfPackageAnnotationsAreFollowed() {
        assertMetaFacts("MetaPackageOnly", expected = true)
        assertMetaFacts("Marker", expected = true)
        assertMetaFacts("RuntimeKept", expected = false)
        assertMetaFacts("TypeUseMeta", expected = null)
    }

    fun testUnannotatedPackageDeclarationHasNoAnnotation() {
        val statement = configurePackageInfo("")
        assertFalse(PackageInfoFacts.isCompiledToClass(statement))
        assertEquals(false, DeclarationAnnotationFacts.isAnnotatedWith(statement, "$PACKAGE.Marker"))
        assertEquals(false, MetaAnnotationFacts.matches(statement, "$PACKAGE.Marker"))
    }

    /** As for a class, `and()` and `or()` need the undecided side of a selector only when the other one does not decide it. */
    fun testSelectorWithAnUndecidedSideIsDecidedByTheOtherOne() {
        val statement = configurePackageInfo("@$PACKAGE.Marker")
        val undecided = PredicateExpr.AreAssignableTo("java.lang.Runnable", expected = true)
        val selected = PredicateExpr.ResideInPackages(listOf(PACKAGE))
        val notSelected = PredicateExpr.ResideOutsideOfPackages(listOf(PACKAGE))
        mapOf(
            undecided to null,
            PredicateExpr.And(undecided, selected) to null,
            PredicateExpr.And(undecided, notSelected) to false,
            PredicateExpr.Or(undecided, selected) to true,
            PredicateExpr.Or(undecided, notSelected) to null,
        ).forEach { (predicate, expected) ->
            val rule = ClassConventionRule(rule(), predicate, ConditionExpr.HaveSimpleNameEndingWith("Info", true), SmartPointerManager.createPointer(statement))
            assertEquals("$predicate", expected, PackageInfoFacts.selection(rule, statement, PACKAGE))
        }
    }

    private fun assertFacts(annotation: String, expected: Boolean?, count: Int = 1, queried: String = annotation) {
        val statement = configurePackageInfo(List(count) { "@$PACKAGE.$annotation" }.joinToString(" "))
        assertTrue(PackageInfoFacts.isCompiledToClass(statement))
        val qualifiedName = "$PACKAGE.$queried"
        val label = "$annotation x$count as $queried"
        assertEquals(label, expected, DeclarationAnnotationFacts.isAnnotatedWith(statement, qualifiedName))
        val pointer = SmartPointerManager.createPointer(statement)
        val selected = ClassConventionRule(rule(), PredicateExpr.AreAnnotatedWith(qualifiedName), ConditionExpr.HaveSimpleNameEndingWith("Info", true), pointer)
        assertEquals(label, expected == true, PackageInfoFacts.matches(selected, statement, PACKAGE))
        val notSelected = selected.copy(predicate = PredicateExpr.AreNotAnnotatedWith(qualifiedName))
        assertEquals(label, expected == false, PackageInfoFacts.matches(notSelected, statement, PACKAGE))
        for (required in listOf(true, false)) {
            val condition = ClassConventionRule(rule(), PredicateExpr.All, ConditionExpr.BeAnnotatedWith(qualifiedName, required), pointer)
            val violated = expected != null && expected != required
            assertEquals("$label required=$required", if (violated) 1 else 0, PackageInfoFacts.violations(condition, statement, PACKAGE).size)
        }
        // noClasses().should().beAnnotatedWith(X)
        val banned = ClassConventionRule(rule(), PredicateExpr.All, ConditionExpr.BeAnnotatedWith(qualifiedName, true), pointer, polarity = RulePolarity.NEGATIVE)
        assertEquals(label, if (expected == true) 1 else 0, PackageInfoFacts.violations(banned, statement, PACKAGE).size)
    }

    private fun assertMetaFacts(annotation: String, expected: Boolean?) {
        val statement = configurePackageInfo("@$PACKAGE.$annotation")
        val marker = "$PACKAGE.Marker"
        assertEquals(annotation, expected, MetaAnnotationFacts.matches(statement, marker))
        val pointer = SmartPointerManager.createPointer(statement)
        val selected = ClassConventionRule(rule(), PredicateExpr.AreMetaAnnotatedWith(marker, true), ConditionExpr.HaveSimpleNameEndingWith("Info", true), pointer)
        assertEquals(annotation, expected == true, PackageInfoFacts.matches(selected, statement, PACKAGE))
        for (required in listOf(true, false)) {
            val condition = ClassConventionRule(rule(), PredicateExpr.All, ConditionExpr.BeMetaAnnotatedWith(marker, required), pointer)
            val violated = expected != null && expected != required
            assertEquals("$annotation required=$required", if (violated) 1 else 0, PackageInfoFacts.violations(condition, statement, PACKAGE).size)
        }
        // classes().that().areInterfaces().should().notBeMetaAnnotatedWith(X)
        val interfaces = ClassConventionRule(rule(), PredicateExpr.AreInterfaces(expected = true), ConditionExpr.BeMetaAnnotatedWith(marker, false), pointer)
        assertTrue(PackageInfoFacts.matches(interfaces, statement, PACKAGE))
        assertEquals(annotation, if (expected == true) 1 else 0, PackageInfoFacts.violations(interfaces, statement, PACKAGE).size)
    }

    private fun configurePackageInfo(annotations: String): PsiPackageStatement {
        myFixture.configureByText("package-info.java", "$annotations\npackage $PACKAGE;\n")
        return checkNotNull((myFixture.file as PsiJavaFile).packageStatement)
    }

    private fun rule() = RuleId(null, RuleMemberKind.FIELD, "pkg")
}
