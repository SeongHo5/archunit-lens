package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.roots.LanguageLevelModuleExtension
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.pom.java.LanguageLevel
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Package dependency bans warn where ArchUnit 1.4.1 reads a dependency from the class file: accesses on the accessed
 * name, other dependencies on the type that causes them, and nothing for source-only references. The verdicts per
 * class are compared with real ArchUnit in the `dependencyBan` oracle scenarios; these tests pin the locations.
 */
class DependencyEvidenceInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        listOf(
            "com/example/ArchitectureRules.java" to "ArchitectureRules.java",
            "com/example/infrastructure/Infra.java" to "Infra.java",
            "com/example/infrastructure/InfraSupport.java" to "InfraSupport.java",
            "com/example/shared/Holder.java" to "Holder.java",
        ).forEach { (path, name) -> myFixture.addFileToProject("src/test/java/$path", testData(name)) }
    }

    fun testAccessesWarnOnTheAccessedNameAndOtherDependenciesOnTheirType() {
        configure("Locations.java")

        assertEquals(
            listOf(
                "@Marker" to dependency("annotation", "com.example.infrastructure.InfraSupport\$Marker"),
                "Locations extends Infra" to dependency("inheritance", INFRA),
                "List<Infra>" to dependency("fieldType", INFRA),
                "<T extends Infra>" to dependency("typeParameterBound", INFRA),
                "> Infra convert" to dependency("returnType", INFRA),
                "(Infra source)" to dependency("parameterType", INFRA),
                "throws Failure" to dependency("throwsClause", "com.example.infrastructure.InfraSupport\$Failure"),
                "Holder.get().doIt()" to dependency("methodCall", INFRA),
                "Holder.get().name" to dependency("fieldAccess", INFRA),
                "Infra.created =" to dependency("fieldAccess", INFRA),
                "Infra::new" to dependency("constructorReference", INFRA),
                "source::doIt" to dependency("methodReference", INFRA),
                "new Infra()" to dependency("constructorCall", INFRA),
                "instanceof Infra" to dependency("instanceofCheck", INFRA),
                "Infra.class" to dependency("classLiteral", INFRA),
            ).map { (context, message) -> highlightIn(context) to message },
            warnings(),
        )
    }

    fun testSourceOnlyReferencesDoNotWarnUnlikeAFieldTypeInTheSameClass() {
        configure("SourceOnly.java")

        // Imports, Javadoc, a SOURCE annotation, local variable types, casts, type arguments in code, an inlined
        // constant, and an array creation leave nothing in the class file; the field type does.
        assertEquals(listOf(highlightIn("    Infra field;") to dependency("fieldType", INFRA)), warnings())
    }

    fun testCallsThatJavacGeneratesWarnOnTheExpressionThatCausesThem() {
        configure("Generated.java")

        assertEquals(
            listOf(
                highlightIn("var resource") to dependency("methodCall", "com.example.infrastructure.InfraSupport\$Resource"),
                highlightIn(": Holder.items()") to dependency("methodCall", "com.example.infrastructure.InfraSupport\$Items"),
                highlightIn("switch (Holder.kind())") to dependency("methodCall", "com.example.infrastructure.InfraSupport\$Kind"),
            ),
            warnings(),
        )
    }

    fun testRecordPatternsCallAccessorsWhileTypePatternsAndPatternSwitchesStaySilent() {
        withLanguageLevel(LanguageLevel.JDK_21) {
            configure("Patterns.java")

            val point = "com.example.infrastructure.InfraSupport\$Point"
            // The instanceof check and the accessor calls of the first pattern share one element: one warning.
            assertEquals(
                listOf(
                    highlightIn("instanceof Point(") to dependency("instanceofCheck", point),
                    highlightIn("case Point(") to dependency("methodCall", point),
                ),
                warnings(),
            )
        }
    }

    fun testAnnotationMemberValuesWarnOnTheValueOrOnTheAnnotationForDefaults() {
        configure("Annotated.java")

        val kind = "com.example.infrastructure.InfraSupport\$Kind"
        assertEquals(
            listOf(
                highlightIn("@Described(") to dependency("annotationMember", kind),
                highlightIn("type = Infra") to dependency("annotationMember", INFRA),
                highlightIn("@Described\n") to dependency("annotationMember", kind),
            ),
            warnings(),
        )
    }

    fun testAnnotationTypeThatNamesItselfInADefaultEndsTheTraversal() {
        addShared("CyclicDefaults.java")
        configure("SelfLooping.java")

        assertEquals(
            listOf(
                highlightIn("@Looping") to dependency("annotationMember", INFRA),
                highlightIn("Infra field;") to dependency("fieldType", INFRA),
            ),
            warnings(),
        )
    }

    fun testAnnotationTypesThatNameEachOtherInDefaultsEndTheTraversal() {
        addShared("CyclicDefaults.java")
        configure("MutualLooping.java")

        assertEquals(
            listOf(
                highlightIn("@First") to dependency("annotationMember", INFRA),
                highlightIn("Infra field;") to dependency("fieldType", INFRA),
            ),
            warnings(),
        )
    }

    fun testRepeatedAnnotationWarnsForTheDefaultsOfItsContainerOnEveryRepetition() {
        addShared("RepeatableMarks.java")
        configure("RepeatedMarks.java")

        // The single annotation is recorded as itself, which names nothing; the repeated one as its container.
        assertEquals(
            listOf(
                highlightIn("@Mark\n    @Mark") to dependency("annotationMember", INFRA),
                highlightIn("@Mark\n    void repeated") to dependency("annotationMember", INFRA),
            ),
            warnings(),
        )
    }

    fun testEnumSwitchCallsOrdinalWithoutCaseLabelsButNotOnATypeVariableOrCapturedSelector() {
        withLanguageLevel(LanguageLevel.JDK_21) {
            configure("EnumSwitches.java")

            val kind = "com.example.infrastructure.InfraSupport\$Kind"
            assertEquals(
                listOf(
                    highlightIn("switch (Holder.kind())") to dependency("methodCall", kind),
                    highlightIn("<K extends Kind>") to dependency("typeParameterBound", kind),
                    highlightIn("(K kind)") to dependency("parameterType", kind),
                ),
                warnings(),
            )
        }
    }

    fun testBridgeMethodsWarnOnTheOverridingMethodWhenTheErasedSignatureDiffers() {
        addShared("Bridging.java")
        configure("Bridges.java")

        // The overload, which overrides nothing, and the bridge method that takes Object stay silent.
        assertEquals(
            listOf(
                highlightIn("accept(SubInfra value)") to dependency("parameterType", INFRA),
                highlightIn("SubInfra make()") to dependency("returnType", INFRA),
                highlightIn("run(String input)") to dependency("throwsClause", "com.example.infrastructure.InfraSupport\$Failure"),
            ),
            warnings(),
        )
    }

    fun testMembersThatJavacGeneratesWarnOnTheAnonymousBaseTheCapturedReadOrTheClassName() {
        addShared("Bridging.java")
        addShared("Bases.java")
        configure("Synthesized.java")

        // The constructor of the Generic<SubInfra> and ObjectTaking bodies takes no Infra, the argument is no capture,
        // the second read repeats a captured variable, and the classes nested in the capturing classes capture nothing.
        assertEquals(
            listOf(
                "new InfraTaking(" to dependency("parameterType", INFRA),
                "Object first = infra" to dependency("fieldType", INFRA),
                "return new Thread()" to dependency("fieldType", INFRA),
                "return local;" to dependency("fieldType", INFRA),
                "class LocalHolder" to dependency("fieldType", INFRA),
                "Object live = removed" to dependency("fieldType", INFRA),
                "new Cloneable()" to dependency("fieldType", INFRA),
                "class InheritedBridge" to dependency("parameterType", INFRA),
            ).map { (context, message) -> highlightIn(context) to message },
            warnings(),
        )
    }

    fun testInheritedBridgeMethodsWithTheSameDescriptorKeepTheirOwnThrowsClauses() {
        configure("InheritedBridges.java")

        // The bridge first(Object) throws Exception, which the rule does not ban; only second(Object) warns on Bridged.
        val failure = "com.example.selfcontained.InheritedBridges\$SelfFailure"
        assertEquals(
            listOf(
                "throws SelfFailure;" to dependency("throwsClause", failure, SELF_RULE, SELF_PATTERN),
                "class Bridged" to dependency("throwsClause", failure, SELF_RULE, SELF_PATTERN),
                "extends Implementations" to dependency("inheritance", "com.example.selfcontained.InheritedBridges\$Implementations", SELF_RULE, SELF_PATTERN),
                "implements Throwing<String>" to dependency("inheritance", "com.example.selfcontained.InheritedBridges\$Throwing", SELF_RULE, SELF_PATTERN),
            ).map { (context, message) -> highlightIn(context) to message },
            warnings(),
        )
    }

    fun testNestedPatternsOfMergedSwitchCasesStaySilentUnlikeThoseOfASingleCase() {
        withLanguageLevel(LanguageLevel.JDK_21) {
            configure("MergedCases.java")

            assertEquals(listOf(highlightIn("Wrapper(Infra single)") to dependency("instanceofCheck", INFRA)), warnings())
        }
    }

    fun testCompactCanonicalConstructorWarnsOnlyOnTheWrittenRecordComponents() {
        configure("CompactRecord.java")

        assertEquals(
            listOf(
                "@Marker" to dependency("annotation", "com.example.infrastructure.InfraSupport\$Marker"),
                "Infra first" to dependency("fieldType", INFRA),
                "Infra second" to dependency("fieldType", INFRA),
            ).map { (context, message) -> highlightIn(context) to message },
            warnings(),
        )
        val file = myFixture.file
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        assertEquals(3, holder.results.size)
        holder.results.forEach { problem ->
            assertTrue("${problem.psiElement} is not physical", problem.psiElement.isPhysical)
            assertSame(file, problem.psiElement.containingFile)
        }
    }

    /**
     * A constructor call warns only when javac compiles it into a call of the constructor. From IntelliJ IDEA 2025.3 the
     * platform resolves a call of a class without constructors whatever its arguments, the accessibility or
     * abstractness of the class, or the enclosing instance, so each call that does not compile is paired with one that
     * does.
     */
    fun testConstructorCallsWarnOnlyWhenTheyCompile() {
        myFixture.addFileToProject("src/test/java/com/example/infrastructure/InfraConstructed.java", testData("InfraConstructed.java"))
        configure("ConstructorCalls.java")
        val constructed = "com.example.infrastructure.InfraConstructed"

        assertEquals(
            listOf(
                highlightIn("new Infra()") to dependency("constructorCall", INFRA),
                highlightIn("new InfraConstructed.Concrete()") to dependency("constructorCall", "$constructed\$Concrete"),
                highlightIn("new InfraConstructed.Visible()") to dependency("constructorCall", "$constructed\$Visible"),
                highlightIn("NoArguments extends Infra") to dependency("inheritance", INFRA),
                highlightIn("NoArguments() {\n            super()") to dependency("constructorCall", INFRA),
                highlightIn("WrongArguments extends Infra") to dependency("inheritance", INFRA),
                highlightIn("WithEnclosingInstance extends Inner") to dependency("inheritance", "$constructed\$Inner"),
                highlightIn("(InfraConstructed outer)") to dependency("parameterType", constructed),
                highlightIn("outer.super()") to dependency("constructorCall", "$constructed\$Inner"),
                highlightIn("WithoutEnclosingInstance extends Inner") to dependency("inheritance", "$constructed\$Inner"),
            ),
            warnings(
                ExpectedErrors(
                    "constructor calls that do not compile",
                    "new Infra(1)",
                    "new InfraConstructed.Abstract()",
                    "new InfraConstructed.Hidden()",
                    "super(1)",
                    "WithoutEnclosingInstance extends Inner",
                ),
            ),
        )
    }

    /**
     * javac removes the branch or operand that a constant condition does not select, and the right operand of `&&` and
     * `||` that a constant left operand decides, so only the selected code and the code under a non-constant condition
     * warn (#284). The removed code holds a call, a method reference, an anonymous class, a construction, a class
     * literal, an `instanceof` check, and a field access.
     */
    fun testCodeThatJavacRemovesForAConstantConditionDoesNotWarnUnlikeTheSelectedCode() {
        addShared("Flags.java")
        configure("ConstantConditions.java")

        assertEquals(
            listOf(
                "Holder.get().doIt()" to dependency("methodCall", INFRA),
                "Infra.created =" to dependency("fieldAccess", INFRA),
                "? null : Holder.get().name" to dependency("fieldAccess", INFRA),
                "value instanceof Infra && DEBUG" to dependency("instanceofCheck", INFRA),
            ).map { (context, message) -> highlightIn(context) to message },
            warnings(),
        )
    }

    /**
     * The arguments of `new Thread(args) { }` belong to the class around the anonymous class (#139), so the call of
     * `create()` there is no dependency, while the same call in the body of the anonymous class is one.
     */
    fun testAClassDoesNotDependOnItselfButOnItsArrayTypeAndFromItsNestedClasses() {
        configure("SelfReference.java")

        assertEquals(
            listOf(
                highlightIn("Neighbor neighbor") to dependency("fieldType", "com.example.selfcontained.Neighbor", SELF_RULE, SELF_PATTERN),
                highlightIn("SelfReference[] others") to
                    dependency("fieldType", "com.example.selfcontained.SelfReference[]", SELF_RULE, SELF_PATTERN),
                highlightIn("return create()") to dependency("methodCall", "com.example.selfcontained.SelfReference", SELF_RULE, SELF_PATTERN),
                highlightIn("SelfReference.create()") to
                    dependency("methodCall", "com.example.selfcontained.SelfReference", SELF_RULE, SELF_PATTERN),
            ),
            warnings(),
        )
    }

    private fun configure(name: String) {
        myFixture.configureByText(name, testData(name))
    }

    private fun addShared(name: String) {
        myFixture.addFileToProject("src/test/java/com/example/shared/$name", testData(name))
    }

    /** Warnings of the file in document order, as the highlighted range and the message. */
    private fun warnings(expected: ExpectedErrors? = null): List<Pair<IntRange, String>> {
        val warnings = myFixture.checkedHighlighting(expected).archUnitLensWarnings()
        assertOneWarningPerElementAndRequirement(warnings)
        return warnings.sortedBy { it.startOffset }.map { IntRange(it.startOffset, it.endOffset - 1) to withoutRequirements(it.description).orEmpty() }
    }

    /**
     * The range of the element that a warning in [context] must highlight: the last identifier, `new` keyword, or
     * qualified call of the context, which is unique in the fixture.
     */
    private fun highlightIn(context: String): IntRange {
        val text = myFixture.file.text
        val contextStart = text.indexOf(context)
        assertTrue("Missing context '$context'", contextStart >= 0 && text.indexOf(context, contextStart + 1) < 0)
        val highlighted = HIGHLIGHTED_PARTS.getValue(context.trim())
        val start = text.indexOf(highlighted, contextStart)
        return IntRange(start, start + highlighted.length - 1)
    }

    private fun dependency(
        kind: String,
        target: String,
        rule: String = DOMAIN_RULE,
        pattern: String = "..infrastructure..",
    ): String = listOf(
        ruleLinePrefix("ArchitectureRules.$rule"),
        ArchUnitLensBundle.message(
            "inspection.problem.dependency",
            ArchUnitLensBundle.message("inspection.problem.dependency.$kind"),
            target,
            pattern,
        ),
    ).joinToString("\n")

    private fun withLanguageLevel(level: LanguageLevel, action: () -> Unit) {
        val original = ModuleRootManager.getInstance(module).getModuleExtension(LanguageLevelModuleExtension::class.java).languageLevel
        setModuleLanguageLevel(level)
        try {
            action()
        } finally {
            setModuleLanguageLevel(original)
        }
    }

    private fun setModuleLanguageLevel(level: LanguageLevel?) {
        ModuleRootModificationUtil.updateModel(module) {
            it.getModuleExtension(LanguageLevelModuleExtension::class.java).languageLevel = level
        }
    }

    private fun testData(name: String): String = Path.of("src/test/testData/javaSources/dependencyEvidence", name).toFile().readText()

    private companion object {
        const val DOMAIN_RULE = "domain_must_not_depend_on_infrastructure"
        const val SELF_RULE = "selfcontained_must_not_depend_on_selfcontained"
        const val SELF_PATTERN = "..selfcontained.."
        const val INFRA = "com.example.infrastructure.Infra"

        /** The part of each context that the warning highlights. */
        val HIGHLIGHTED_PARTS = mapOf(
            "@Marker" to "Marker",
            "Locations extends Infra" to "Infra",
            "List<Infra>" to "Infra",
            "<T extends Infra>" to "Infra",
            "> Infra convert" to "Infra",
            "(Infra source)" to "Infra",
            "throws Failure" to "Failure",
            "Holder.get().doIt()" to "doIt",
            "Holder.get().name" to "name",
            "Infra.created =" to "created",
            "Infra::new" to "new",
            "source::doIt" to "doIt",
            "new Infra()" to "Infra",
            "instanceof Infra" to "Infra",
            "Infra.class" to "Infra",
            "Infra field;" to "Infra",
            "var resource" to "resource",
            ": Holder.items()" to "Holder.items()",
            "switch (Holder.kind())" to "Holder.kind()",
            "instanceof Point(" to "Point",
            "case Point(" to "Point",
            "@Described(" to "Described",
            "type = Infra" to "Infra",
            "@Described" to "Described",
            "Neighbor neighbor" to "Neighbor",
            "SelfReference[] others" to "SelfReference",
            "return create()" to "create",
            "SelfReference.create()" to "create",
            "@Looping" to "Looping",
            "@First" to "First",
            "@Mark\n    @Mark" to "Mark",
            "@Mark\n    void repeated" to "Mark",
            "<K extends Kind>" to "Kind",
            "(K kind)" to "K",
            "Wrapper(Infra single)" to "Infra",
            "Infra first" to "Infra",
            "Infra second" to "Infra",
            "new InfraConstructed.Concrete()" to "Concrete",
            "new InfraConstructed.Visible()" to "Visible",
            "NoArguments extends Infra" to "Infra",
            "NoArguments() {\n            super()" to "super",
            "WrongArguments extends Infra" to "Infra",
            "WithEnclosingInstance extends Inner" to "Inner",
            "(InfraConstructed outer)" to "InfraConstructed",
            "outer.super()" to "super",
            "WithoutEnclosingInstance extends Inner" to "Inner",
            "? null : Holder.get().name" to "name",
            "value instanceof Infra && DEBUG" to "Infra",
            "accept(SubInfra value)" to "accept",
            "SubInfra make()" to "make",
            "run(String input)" to "run",
            "new InfraTaking(" to "InfraTaking",
            "Object first = infra" to "infra",
            "return new Thread()" to "Thread",
            "return local;" to "local",
            "class LocalHolder" to "LocalHolder",
            "class InheritedBridge" to "InheritedBridge",
            "Object live = removed" to "removed",
            "new Cloneable()" to "Cloneable",
            "throws SelfFailure;" to "SelfFailure",
            "extends Implementations" to "Implementations",
            "implements Throwing<String>" to "Throwing<String>",
            "class Bridged" to "Bridged",
        )
    }
}
