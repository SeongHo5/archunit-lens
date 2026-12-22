package io.github.archunitlens.rules.evaluator

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.testing.testData
import java.nio.file.Path

private const val PACKAGE = "com.example.decl"

class DeclarationAnnotationFactsTest : BasePlatformTestCase() {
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
    }

    fun testRetentionPolicyDecidesDirectMatchesOnClassesFieldsMethodsAndConstructors() {
        assertDirectFacts("SourceOnly", classExpected = false, memberExpected = false)
        assertDirectFacts("ClassKept", classExpected = true, memberExpected = true)
        assertDirectFacts("RuntimeKept", classExpected = true, memberExpected = true)
        assertDirectFacts("DefaultKept", classExpected = true, memberExpected = true)
    }

    fun testRepeatedAnnotationIsStoredOnlyAsItsContainer() {
        assertDirectFacts("Foo", classExpected = true, memberExpected = true)
        assertDirectFacts("Foo", classExpected = false, memberExpected = false, count = 2)
        assertDirectFacts("Foo", classExpected = true, memberExpected = true, count = 2, queried = "Foos")
        assertDirectFacts("Foo", classExpected = false, memberExpected = false, queried = "Foos")
    }

    fun testTypeUseOnlyTargetIsNotAMemberDeclarationAnnotation() {
        assertDirectFacts("TypeUseOnly", classExpected = true, memberExpected = false)
        assertDirectFacts("DeclarationAndTypeUse", classExpected = true, memberExpected = true)
        assertDirectFacts("DeclarationOnly", classExpected = true, memberExpected = true)
        val field = configureTarget("@$PACKAGE.FieldAndTypeUse").fields.single()
        assertEquals(true, DeclarationAnnotationFacts.isAnnotatedWith(field, "$PACKAGE.FieldAndTypeUse"))
    }

    fun testUndeterminedRetentionTargetOrContainerFailsClosed() {
        assertDirectFacts("UnknownRetention", classExpected = null, memberExpected = null)
        assertDirectFacts("UnknownTarget", classExpected = true, memberExpected = null)
        assertDirectFacts("UnknownContainer", classExpected = null, memberExpected = null, count = 2)
        assertDirectFacts("NotRepeatable", classExpected = null, memberExpected = null, count = 2)
    }

    fun testMetaAnnotationPathUsesTheSameDeclarationAnnotations() {
        assertMetaFacts("MetaFoo", count = 1, classExpected = true, memberExpected = true)
        assertMetaFacts("MetaFoo", count = 2, classExpected = false, memberExpected = false)
        assertMetaFacts("TypeUseMeta", count = 1, classExpected = true, memberExpected = false)
    }

    fun testRetentionAndDeclarationTargetFactsAreThreeValued() {
        fun type(name: String) = JavaPsiFacade.getInstance(project).findClass("$PACKAGE.$name", GlobalSearchScope.allScope(project))!!
        assertEquals(false, DeclarationAnnotationFacts.isRetainedInClassFile(type("SourceOnly")))
        listOf("ClassKept", "RuntimeKept", "DefaultKept").forEach {
            assertEquals(it, true, DeclarationAnnotationFacts.isRetainedInClassFile(type(it)))
        }
        assertNull(DeclarationAnnotationFacts.isRetainedInClassFile(type("UnknownRetention")))

        val aClass = configureTarget("")
        aClass.members().forEach { (member, _) ->
            assertEquals(member.name, false, DeclarationAnnotationFacts.isDeclarationAnnotationOn(type("TypeUseOnly"), member))
            assertEquals(member.name, true, DeclarationAnnotationFacts.isDeclarationAnnotationOn(type("DeclarationAndTypeUse"), member))
            assertEquals(member.name, true, DeclarationAnnotationFacts.isDeclarationAnnotationOn(type("DefaultKept"), member))
            assertNull(member.name, DeclarationAnnotationFacts.isDeclarationAnnotationOn(type("UnknownTarget"), member))
        }
        assertEquals(true, DeclarationAnnotationFacts.isDeclarationAnnotationOn(type("TypeUseOnly"), aClass))
    }

    fun testRepeatedUnresolvedAnnotationIsUnknownForAnyQuery() {
        val repeated = configureTarget("@$PACKAGE.Missing @$PACKAGE.Missing")
        val pointer = SmartPointerManager.createPointer(repeated)
        for (queried in listOf("$PACKAGE.Missing", "$PACKAGE.Missings", "$PACKAGE.Marker")) {
            assertNull(queried, DeclarationAnnotationFacts.isAnnotatedWith(repeated, queried))
            repeated.members().forEach { (member, _) -> assertNull(queried, DeclarationAnnotationFacts.isAnnotatedWith(member, queried)) }
            val required = ClassConventionRule(RuleId(null, RuleMemberKind.FIELD, "decl"), PredicateExpr.All, ConditionExpr.BeAnnotatedWith(queried, true), pointer)
            assertEquals(queried, 0, ClassSubjectEvaluator.violations(required, repeated, PACKAGE).size)
        }

        val single = configureTarget("@$PACKAGE.Missing")
        assertEquals(false, DeclarationAnnotationFacts.isAnnotatedWith(single, "$PACKAGE.Missings"))
        val required = ClassConventionRule(RuleId(null, RuleMemberKind.FIELD, "decl"), PredicateExpr.All, ConditionExpr.BeAnnotatedWith("$PACKAGE.Missings", true), pointer)
        assertEquals(1, ClassSubjectEvaluator.violations(required, single, PACKAGE).size)
    }

    fun testUnresolvedAnnotationTypeIsUnknownOnEveryPath() {
        val aClass = configureTarget("@$PACKAGE.Missing")
        val qualifiedName = "$PACKAGE.Missing"
        val pointer = SmartPointerManager.createPointer(aClass)
        assertNull(DeclarationAnnotationFacts.isAnnotatedWith(aClass, qualifiedName))
        assertNull(ClassSubjectEvaluator.matchesPredicate(aClass, PACKAGE, PredicateExpr.AreAnnotatedWith(qualifiedName)))
        assertNull(MetaAnnotationFacts.matches(aClass, qualifiedName))
        assertNull(DeclarationAnnotationFacts.isAnnotatedWith(aClass.fields.single(), qualifiedName))
        assertEquals(false, DeclarationAnnotationFacts.isAnnotatedWith(aClass, "$PACKAGE.Marker"))
        assertEquals(false, DeclarationAnnotationFacts.isAnnotatedWith(aClass, "$PACKAGE.Missing\$Inner"))
        assertNull(DeclarationAnnotationFacts.isAnnotatedWith(aClass, "$PACKAGE.Outer\$Missing"))
        assertNull(DeclarationAnnotationFacts.isAnnotatedWith(aClass, "other.Missing"))
        for (required in listOf(true, false)) {
            val sameSimpleName = ClassConventionRule(RuleId(null, RuleMemberKind.FIELD, "decl"), PredicateExpr.All, ConditionExpr.BeAnnotatedWith(qualifiedName, required), pointer)
            assertEquals("same simple name required=$required", 0, ClassSubjectEvaluator.violations(sameSimpleName, aClass, PACKAGE).size)
            val otherName = ClassConventionRule(RuleId(null, RuleMemberKind.FIELD, "decl"), PredicateExpr.All, ConditionExpr.BeAnnotatedWith("$PACKAGE.Marker", required), pointer)
            assertEquals("other simple name required=$required", if (required) 1 else 0, ClassSubjectEvaluator.violations(otherName, aClass, PACKAGE).size)
        }
        assertEquals(0, ClassSubjectEvaluator.violations(forbiddenAnnotationRule(qualifiedName, pointer), aClass, PACKAGE).size)
        assertFalse(DeclarationAnnotationFacts.of(aClass.modifierList!!.annotations.single())?.matches(qualifiedName) == true)
        assertFalse(ClassSubjectEvaluator.matches(exclusivityRule(qualifiedName, pointer), aClass, PACKAGE))

        val withResolved = configureTarget("@$PACKAGE.Missing @$PACKAGE.DefaultKept")
        val forbidden = ClassConventionRule(RuleId(null, RuleMemberKind.FIELD, "decl"), PredicateExpr.All, ConditionExpr.BeAnnotatedWith("$PACKAGE.DefaultKept", false), pointer)
        assertEquals(1, ClassSubjectEvaluator.violations(forbidden, withResolved, PACKAGE).size)
    }

    private fun assertDirectFacts(
        annotation: String,
        classExpected: Boolean?,
        memberExpected: Boolean?,
        count: Int = 1,
        queried: String = annotation,
    ) {
        val aClass = configureTarget(List(count) { "@$PACKAGE.$annotation" }.joinToString(" "))
        val qualifiedName = "$PACKAGE.$queried"
        assertClassFacts(aClass, qualifiedName, classExpected, "$annotation x$count as $queried on class")
        aClass.members().forEach { (member, subject) ->
            assertMemberFacts(member, subject, qualifiedName, memberExpected, "$annotation x$count as $queried on ${member.name}")
        }
    }

    private fun assertClassFacts(aClass: PsiClass, qualifiedName: String, expected: Boolean?, label: String) {
        val pointer = SmartPointerManager.createPointer(aClass)
        assertEquals(label, expected, DeclarationAnnotationFacts.isAnnotatedWith(aClass, qualifiedName))
        assertEquals(label, expected, MetaAnnotationFacts.matches(aClass, qualifiedName))
        assertEquals(label, expected, ClassSubjectEvaluator.matchesPredicate(aClass, PACKAGE, PredicateExpr.AreAnnotatedWith(qualifiedName)))
        assertEquals(label, expected?.not(), ClassSubjectEvaluator.matchesPredicate(aClass, PACKAGE, PredicateExpr.AreNotAnnotatedWith(qualifiedName)))
        for (required in listOf(true, false)) {
            val rule = ClassConventionRule(RuleId(null, RuleMemberKind.FIELD, "decl"), PredicateExpr.All, ConditionExpr.BeAnnotatedWith(qualifiedName, required), pointer)
            val violated = expected != null && expected != required
            assertEquals("$label required=$required", if (violated) 1 else 0, ClassSubjectEvaluator.violations(rule, aClass, PACKAGE).size)
        }
        assertEquals(label, if (expected == true) 1 else 0, ClassSubjectEvaluator.violations(forbiddenAnnotationRule(qualifiedName, pointer), aClass, PACKAGE).size)
        // The inspection anchors the warning on each annotation that this fact proves.
        aClass.modifierList!!.annotations.forEach { annotation ->
            assertEquals(label, expected == true, DeclarationAnnotationFacts.of(annotation)?.matches(qualifiedName) == true)
        }
        assertEquals(label, expected == true, ClassSubjectEvaluator.matches(exclusivityRule(qualifiedName, pointer), aClass, PACKAGE))
    }

    /** `classes().that().areAnnotatedWith(qualifiedName).should().notBeAnnotatedWith(Marker)`. */
    private fun exclusivityRule(qualifiedName: String, pointer: SmartPsiElementPointer<out PsiElement>) = ClassConventionRule(
        RuleId(null, RuleMemberKind.FIELD, "decl"),
        PredicateExpr.AreAnnotatedWith(qualifiedName),
        ConditionExpr.BeAnnotatedWith("$PACKAGE.Marker", required = false),
        pointer,
    )

    /** `noClasses().that().resideInAPackage("..decl..").should().beAnnotatedWith(qualifiedName)`. */
    private fun forbiddenAnnotationRule(qualifiedName: String, pointer: SmartPsiElementPointer<out PsiElement>) = ClassConventionRule(
        RuleId(null, RuleMemberKind.FIELD, "decl"),
        PredicateExpr.ResideInPackages(listOf("..decl..")),
        ConditionExpr.BeAnnotatedWith(qualifiedName, required = true),
        pointer,
        polarity = RulePolarity.NEGATIVE,
    )

    private fun assertMemberFacts(member: PsiMember, subject: MemberSubjectKind, qualifiedName: String, expected: Boolean?, label: String) {
        val pointer = SmartPointerManager.createPointer(member)
        assertEquals(label, expected, DeclarationAnnotationFacts.isAnnotatedWith(member, qualifiedName))
        assertEquals(label, expected, MetaAnnotationFacts.matches(member, qualifiedName))
        val selected = MemberConventionRule(
            RuleId(null, RuleMemberKind.FIELD, "decl"),
            subject,
            MemberPredicateExpr.IsAnnotatedWith(qualifiedName, metaAnnotated = false),
            MemberConditionExpr.BePrivate,
            sourcePointer = pointer,
        )
        assertEquals(label, expected == true, MemberSubjectEvaluator.matches(selected, member, PACKAGE))
        for (required in listOf(true, false)) {
            for (polarity in listOf(RulePolarity.POSITIVE, RulePolarity.NEGATIVE)) {
                val rule = selected.copy(
                    predicate = MemberPredicateExpr.All,
                    condition = MemberConditionExpr.BeAnnotatedWith(qualifiedName, metaAnnotated = false, required = required),
                    polarity = polarity,
                )
                val violated = expected != null && ((expected == required) == (polarity == RulePolarity.NEGATIVE))
                assertEquals("$label required=$required $polarity", if (violated) 1 else 0, MemberSubjectEvaluator.violations(rule, member).size)
            }
        }
    }

    private fun assertMetaFacts(annotation: String, count: Int, classExpected: Boolean, memberExpected: Boolean) {
        val aClass = configureTarget(List(count) { "@$PACKAGE.$annotation" }.joinToString(" "))
        val marker = "$PACKAGE.Marker"
        val pointer = SmartPointerManager.createPointer(aClass)
        val label = "$annotation x$count"
        assertEquals(label, classExpected, MetaAnnotationFacts.matches(aClass, marker))
        assertEquals(label, classExpected, ClassSubjectEvaluator.matchesPredicate(aClass, PACKAGE, PredicateExpr.AreMetaAnnotatedWith(marker, true)))
        aClass.modifierList!!.annotations.forEach { source ->
            assertEquals(label, classExpected, MetaAnnotationFacts.matches(source, marker) == true)
        }
        aClass.members().forEach { (member, subject) ->
            assertEquals("$label on ${member.name}", memberExpected, MetaAnnotationFacts.matches(member, marker))
            val selected = MemberConventionRule(
                RuleId(null, RuleMemberKind.FIELD, "decl"),
                subject,
                MemberPredicateExpr.IsAnnotatedWith(marker, metaAnnotated = true),
                MemberConditionExpr.BePrivate,
                sourcePointer = pointer,
            )
            assertEquals("$label on ${member.name}", memberExpected, MemberSubjectEvaluator.matches(selected, member, PACKAGE))
        }
    }

    private fun configureTarget(annotations: String): PsiClass {
        val text = testData("javaSources/declarationAnnotations/AnnotatedTarget.java")
            .replace("__ANNOTATIONS__", annotations)
        myFixture.configureByText("AnnotatedTarget.java", text)
        return (myFixture.file as PsiJavaFile).classes.single()
    }

    private fun PsiClass.members(): List<Pair<PsiMember, MemberSubjectKind>> = listOf(
        fields.single() to MemberSubjectKind.Fields,
        methods.single { !it.isConstructor } to MemberSubjectKind.Methods,
        constructors.single() to MemberSubjectKind.Constructors,
    )
}
