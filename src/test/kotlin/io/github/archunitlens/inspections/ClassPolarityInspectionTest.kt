package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitJavaModifierDeclaration
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Warnings of class rules of either polarity whose conditions are joined by `andShould()` and `orShould()`, and of rules
 * of one class (#159). Each test asserts the warnings of whole files, so every class without a warning stands next to a
 * class of the same rule that has one.
 */
class ClassPolarityInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    /** The two class rules of the Problem section of #159, each with the other forms of its polarity. */
    fun testNegativeRulesWarnOnTheClassesThatSatisfyTheCondition() {
        addPolarityRules()
        assertEquals(listOf("@Internal" to "published_classes_are_not_internal"), warnings("polarity/Exposed.java"))
        assertEquals(
            listOf("OrderImpl" to "every_api_name_ends_with_Api", "OrderImpl" to "no_api_class_is_an_Impl"),
            warnings("polarity/api/Api.java"),
        )
    }

    /** One warning for a class that satisfies no alternative, which names them all. */
    fun testAnOrShouldRuleWarnsOnceOnAClassThatSatisfiesNoAlternative() {
        addPolarityRules()
        assertEquals(
            listOf("OrderKey" to "services_are_interfaces_or_enums", "OrderWorker" to "services_are_interfaces_or_enums"),
            warnings("polarity/svc/Services.java"),
        )
        val violations = myFixture.checkedHighlighting().archUnitLensWarnings().map { violationLines(it.description) }.distinct().single()
        assertEquals(listOf(ArchUnitLensBundle.message("inspection.problem.class.unmetAlternatives", "(beInterfaces OR beEnums)")), violations)
    }

    /** ArchUnit joins from left to right, and a negative rule forbids the joined condition as a whole. */
    fun testJoinedConditionsOfEitherPolarity() {
        addPolarityRules()
        assertEquals(
            listOf(
                "Both" to "joined_classes_are_interfaces_or_final_and_marked",
                "Both" to "no_joined_class_is_public_and_final",
                "Both" to "no_joined_class_is_public_or_final",
                "FinalOnly" to "joined_classes_are_interfaces_or_final_and_marked",
                "FinalOnly" to "no_joined_class_is_public_or_final",
                "InternalFinal" to "no_joined_class_is_public_or_final",
                "InternalOnly" to "joined_classes_are_interfaces_or_final_and_marked",
                "Joined" to "joined_classes_are_interfaces_or_final_and_marked",
                "Joined" to "joined_classes_are_interfaces_or_final_and_marked",
                "Joined" to "no_joined_class_is_public_or_final",
                "Neither" to "joined_classes_are_interfaces_or_final_and_marked",
                "Neither" to "joined_classes_are_interfaces_or_final_and_marked",
                "Port" to "joined_classes_are_interfaces_or_final_and_marked",
            ),
            warnings("polarity/joined/Joined.java"),
        )
        val forbidden = myFixture.checkedHighlighting().archUnitLensWarningsByRule()
            .single { (rule, warning) -> rule == "no_joined_class_is_public_and_final" && warning.text == "Both" }.second
        assertTrue(
            forbidden.description,
            ArchUnitLensBundle.message("inspection.problem.class.forbiddenCondition", "(bePublic AND haveModifier(FINAL))") in
                violationLines(forbidden.description),
        )
    }

    /**
     * An annotation that does not resolve may be the one that the rule names. A side that decides the joined condition
     * alone still decides the verdict; otherwise neither polarity warns, and the editor pass withholds the verdict.
     */
    fun testAnUndecidedSideWithholdsTheVerdictUnlessTheOtherSideDecidesIt() {
        addPolarityRules()
        val positive = "undecided_classes_are_internal_or_interfaces"
        val negativeOr = "no_undecided_class_is_internal_or_an_enum"
        val negativeAnd = "no_undecided_class_is_internal_and_an_enum"
        assertEquals(
            listOf(
                "DecidedClass" to positive,
                "InternalClass" to negativeOr,
                "UndecidedEnum" to negativeOr,
            ),
            warnings("polarity/undecided/Undecided.java"),
        )
        assertEquals(
            setOf(
                "UndecidedClass" to positive,
                "UndecidedClass" to negativeOr,
                "UndecidedInterface" to negativeOr,
                "UndecidedEnum" to positive,
                "UndecidedEnum" to negativeAnd,
            ),
            withheldVerdicts(),
        )
    }

    /** javac writes no class for the classes of a removed branch, which are neither reported nor withheld. */
    fun testClassesInRemovedCodeAreNotEvaluated() {
        addPolarityRules()
        val undecidedRule = "removed_classes_are_top_level_or_internal"
        val rules = listOf("no_removed_class_is_nested", undecidedRule, "removed_classes_have_top_level_names")
        assertEquals(
            listOf("KeptInCatch", "KeptLocal", "KeptStep", "KeptUndecided", "Thread").flatMap { name -> rules.map { name to it } } -
                ("KeptUndecided" to undecidedRule),
            warnings("polarity/removed/Removed.java"),
        )
        assertEquals(setOf("KeptUndecided" to undecidedRule), withheldVerdicts())

        val outcomes = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiClass::class.java).filterNot { it.name == "Removed" }.associate { aClass ->
            val explained = EvaluationExplainer.explainClass(project, aClass).rules.filter { it.id.name in rules }
            assertEquals(rules.toSet(), explained.map { it.id.name }.toSet())
            (aClass.name ?: "new ${(aClass as PsiAnonymousClass).baseClassReference.text}") to explained.map { it.classRule?.outcome == ExplanationOutcome.RemovedCode }.distinct()
        }
        assertEquals(
            mapOf(
                "new Object" to listOf(true),
                "RemovedLocal" to listOf(true),
                "RemovedStep" to listOf(true),
                "RemovedUndecided" to listOf(true),
                "RemovedInCatch" to listOf(true),
                "new Thread" to listOf(false),
                "KeptLocal" to listOf(false),
                "KeptStep" to listOf(false),
                "KeptUndecided" to listOf(false),
                "KeptInCatch" to listOf(false),
            ),
            outcomes,
        )
    }

    /** `theClass(...)` and `noClass(...)` judge the class of the binary name and no class named like it. */
    fun testARuleOfOneClassJudgesThatClassOnly() {
        addRules("singleClassRules.java", supported = 4)
        assertEquals(
            listOf(
                "Line" to "line_is_public",
                "Order" to "order_is_an_interface_or_enum",
                "Order" to "order_is_not_public",
                "OrderRepository" to "line_does_not_depend_on_the_repository",
            ),
            warnings("single/Order.java"),
        )
        val member = (myFixture.file as PsiJavaFile).classes.single().innerClasses.single()
        assertTrue(
            "The dependency of the member class, not of the class around it or of the local class of the same name",
            myFixture.checkedHighlighting().archUnitLensWarnings().single { it.text == "OrderRepository" }.startOffset in
                member.textRange.startOffset..member.textRange.endOffset,
        )
        assertEmpty(withheldVerdicts())
        assertEmpty(warnings("single/OrderRepository.java"))
    }

    /** The rename that a single forbidden name condition offers is not offered for a joined one, which it might not satisfy. */
    fun testOnlyAConditionThatAFixSatisfiesOffersIt() {
        addPolarityRules()
        warnings("polarity/api/Api.java")
        val rename = ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Api")
        assertEquals(listOf(rename), fixesAt("OrderImpl").filter { it == rename })
        warnings("polarity/Exposed.java")
        val removal = ArchUnitLensBundle.message("quickfix.removeAnnotation.name", "Internal")
        assertEquals(listOf(removal), fixesAt("@Internal").filter { it == removal })
        warnings("polarity/undecided/Undecided.java")
        assertEmpty(fixesAt("InternalClass").filter { it == removal })
    }

    /**
     * The rename also changes a class literal of the rule, but not a String that names the class, with which ArchUnit would
     * then fail the rule because it finds no such class.
     */
    fun testARuleOfOneClassOffersTheRenameOnlyWhenAClassLiteralNamesTheClass() {
        myFixture.addFileToProject("com/example/SingleClassTargets.java", testData("javaSources/classPolarity/SingleClassTargets.java"))
        addRules("singleClassNameRules.java", supported = 5)
        val constant = "ConstantTarget" to "constant"
        val named = listOf("NamedTarget" to "name", "NegativeNamedTarget" to "negative_name")
        val literals = listOf("LiteralTarget" to "literal", "NegativeLiteralTarget" to "negative_literal")
        assertEquals((literals + named + constant).sortedBy { it.first }, warnings("SingleClassTargets.java"))

        val rename = ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Service")
        (named + constant).forEach { (name, rule) ->
            assertEquals(listOf(ArchUnitLensBundle.message("quickfix.goto.name", "ArchitectureRules.$rule")), fixesAt(name).filter { it == rename || rule in it })
        }
        literals.forEach { (name, _) ->
            assertTrue(name, rename in fixesAt(name))
            myFixture.launchAction(myFixture.findSingleIntention(rename))
        }
        val rules = checkNotNull(JavaPsiFacade.getInstance(project).findClass("com.example.ArchitectureRules", GlobalSearchScope.projectScope(project))).text
        assertTrue(rules, "theClass(LiteralTargetService.class)" in rules && "noClass(NegativeLiteralTargetService.class)" in rules)
        assertEquals("the renamed classes comply", (named + constant).sortedBy { it.first }, warnings("SingleClassTargets.java"))
        assertEquals(5, project.service<ArchRuleProjectService>().discoveries().count { it.liveRule != null })
    }

    private fun fixesAt(text: String): List<String> {
        myFixture.editor.caretModel.moveToOffset(myFixture.checkedHighlighting(EXPECTED_ERRORS[myFixture.file.name]).archUnitLensWarnings().first { it.text == text }.startOffset + 1)
        return myFixture.availableIntentions.map { it.text }
    }

    /** The rules whose verdict one editor pass over every element of the open file withholds, each with the name of the class. */
    private fun withheldVerdicts(): Set<Pair<String, String>> {
        val file = myFixture.file
        val withheld = WithheldVerdictCollector()
        val visitor = ArchUnitLensInspection()
            .buildVisitor(ProblemsHolder(InspectionManager.getInstance(project), file, true), ClassHierarchySession(), withheld = withheld)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        val classes = PsiTreeUtil.findChildrenOfType(file, PsiClass::class.java).associateBy { it.textRange }
        return withheld.found.mapTo(HashSet()) { site -> classes.getValue(site.range).name.orEmpty() to site.ruleId.name }
    }

    private fun addPolarityRules() {
        listOf("Published.java", "Internal.java").forEach { name ->
            myFixture.addFileToProject("com/example/polarity/$name", testData("javaSources/classPolarity/$name"))
        }
        addRules("polarityRules.java", supported = 13)
    }

    private fun addRules(
        fileName: String,
        supported: Int,
    ) {
        if (fileName == "singleClassRules.java") {
            listOf("Order.java", "OrderRepository.java").forEach { name ->
                myFixture.addFileToProject("com/example/single/$name", testData("javaSources/classPolarity/$name"))
            }
        }
        myFixture.addFileToProject("com/example/ArchitectureRules.java", testData("archrules/classPolarity/$fileName"))
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), supported, discoveries.count { it.liveRule != null })
    }

    /** Each warning of the file at [path] below `com/example` as highlighted text and rule, sorted. */
    private fun warnings(path: String): List<Pair<String, String>> {
        val target = "com/example/$path"
        if (myFixture.findFileInTempDir(target) == null) {
            myFixture.addFileToProject(target, testData("javaSources/classPolarity/${path.substringAfterLast('/')}"))
        }
        myFixture.configureFromTempProjectFile(target)
        val highlights = myFixture.checkedHighlighting(EXPECTED_ERRORS[myFixture.file.name])
        assertOneWarningPerElementAndRequirement(highlights)
        return highlights.archUnitLensWarningsByRule().map { (rule, warning) -> warning.text to rule }.sortedWith(compareBy({ it.first }, { it.second }))
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}

private val EXPECTED_ERRORS = listOf("Undecided.java", "Removed.java")
    .associateWith { ExpectedErrors("an annotation that does not resolve leaves the rule undecided", "@Internal") }
