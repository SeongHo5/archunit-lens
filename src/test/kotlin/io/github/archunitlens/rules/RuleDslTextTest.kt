package io.github.archunitlens.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `RuleDslText.kt` is the only code in the main source set that turns rule IR nodes into text, and it writes the
 * notation that its header describes. Which places read it, and that they show the same text, is checked by
 * `ArchUnitLensConditionNotationAgreementTest`.
 */
class RuleDslTextTest {
    @Test
    fun noOtherMainSourceFileRendersRuleIrNodes() {
        val sources = File(MAIN_SOURCES).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val generator = sources.single { it.invariantSeparatorsPath.endsWith(GENERATOR) }
        assertTrue(
            "The guard no longer recognizes the generator; adjust RENDERERS to how $GENERATOR is written",
            RENDERERS.all { it.containsMatchIn(generator.readText()) },
        )
        val others = (sources - generator).associate { file -> file.invariantSeparatorsPath to RENDERERS.filter { it.containsMatchIn(file.readText()) } }
            .filterValues { it.isNotEmpty() }
        assertTrue("Render rule IR nodes with dslText() in $GENERATOR instead: $others", others.isEmpty())
    }

    @Test
    fun selectorCallsTakeTheNextCallAsTheirArgument() {
        assertEquals(
            "dependOnClassesThat(resideInPackages(..adapter.., ..infrastructure..))",
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..adapter..", "..infrastructure.."))).dslText(),
        )
        assertEquals(
            "onlyAccessClassesThat(resideInPackages(..domain..))",
            ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ONLY, PredicateExpr.ResideInPackages(listOf("..domain.."))).dslText(),
        )
        assertEquals(
            "areDeclaredInClassesThat(resideInPackages(..a..))",
            MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..a.."))).dslText(),
        )
    }

    @Test
    fun codeAccessLeavesShowTheirTargetAsTheArgument() {
        val field = ConditionExpr.AccessField("com.example.A", "f")
        val method = ConditionExpr.CallMethod("com.example.A", "m", listOf("int", "java.lang.String"))
        val constructor = ConditionExpr.CallConstructor("com.example.A", emptyList())

        assertEquals("com.example.A.f", field.dslTarget())
        assertEquals("accessField(com.example.A.f)", field.dslText())
        assertEquals("com.example.A.m(int, java.lang.String)", method.dslTarget())
        assertEquals("callMethod(com.example.A.m(int, java.lang.String))", method.dslText())
        assertEquals("com.example.A()", constructor.dslTarget())
        assertEquals("callConstructor(com.example.A())", constructor.dslText())
    }

    @Test
    fun nodesAreJoinedInSourceOrder() {
        val condition = ConditionExpr.Or(
            ConditionExpr.And(ConditionExpr.BeInterfaces(true), ConditionExpr.HaveModifier(ClassModifier.FINAL, false)),
            ConditionExpr.HaveSimpleNameEndingWith("Impl", required = true),
        )
        assertEquals("((beInterfaces AND notHaveModifier(FINAL)) OR haveSimpleNameEndingWith(Impl))", condition.dslText())
        assertEquals(
            "(bePrivate AND notBeMetaAnnotatedWith(com.example.A))",
            MemberConditionExpr.And(MemberConditionExpr.BePrivate, MemberConditionExpr.BeAnnotatedWith("com.example.A", metaAnnotated = true, required = false)).dslText(),
        )
    }

    @Test
    fun aLayerRuleIsOneLinePerCallPair() {
        val rule = LayerRule(
            LayerDependencyScope.InAnyPackage(listOf("..a..", "..b..")),
            layers = listOf(LayerDefinition("Web", listOf("..web..", "..rest..")), LayerDefinition("Data", listOf("..data.."), optional = true)),
            constraints = listOf(
                LayerConstraint("Web", DependencyEnd.ORIGIN),
                LayerConstraint("Data", DependencyEnd.ORIGIN, listOf("Web", "Data")),
                LayerConstraint("Data", DependencyEnd.TARGET),
                LayerConstraint("Web", DependencyEnd.TARGET, listOf("Data")),
            ),
            ignoredDependencies = listOf(IgnoredLayerDependency("a.A", "b.B")),
            optionalLayers = true,
        )
        assertEquals(
            listOf(
                "consideringOnlyDependenciesInAnyPackage(..a.., ..b..)",
                "layer(Web).definedBy(..web.., ..rest..)",
                "optionalLayer(Data).definedBy(..data..)",
                "whereLayer(Web).mayNotBeAccessedByAnyLayer",
                "whereLayer(Data).mayOnlyBeAccessedByLayers(Web, Data)",
                "whereLayer(Data).mayNotAccessAnyLayer",
                "whereLayer(Web).mayOnlyAccessLayers(Data)",
                "ignoreDependency(a.A, b.B)",
                "withOptionalLayers(true)",
            ),
            rule.dslLines(),
        )
        // The wording is compared with ArchUnit's own by ArchUnitOracleDifferentialTest.
        assertEquals(
            """
                Layered architecture considering only dependencies in any package ['..a..', '..b..'], consisting of (optional)
                layer 'Web' ('..web..', '..rest..')
                optional layer 'Data' ('..data..')
                where layer 'Web' may not be accessed by any layer
                where layer 'Data' may only be accessed by layers ['Web', 'Data']
                where layer 'Data' may not access any layer
                where layer 'Web' may only access layers ['Data']
            """.trimIndent(),
            rule.archUnitDescription(),
        )
        // The notation has the setting that counts, and the wording has the one that ArchUnit's description states.
        val reasonBeforeTheSetting = LayerRule(LayerDependencyScope.All, emptyList(), emptyList(), optionalLayers = true, describedAsOptional = false)
        assertEquals(listOf("consideringAllDependencies", "withOptionalLayers(true)"), reasonBeforeTheSetting.dslLines())
        assertEquals("Layered architecture considering all dependencies, consisting of", reasonBeforeTheSetting.archUnitDescription())
        assertEquals(listOf("consideringAllDependencies"), LayerRule(LayerDependencyScope.All, emptyList(), emptyList()).dslLines())
        assertEquals("consideringOnlyDependenciesInLayers", LayerDependencyScope.InLayers.dslText())
    }

    /** The notation of an onion rule has the calls of its parts and the constraints that a warning names; ArchUnit describes the parts. */
    @Test
    fun anOnionRuleIsItsPartsAndTheConstraintsOnThem() {
        val parts = OnionParts(listOf("..model..", "..shared.."), applicationServices = emptyList(), adapters = mapOf("rest" to listOf("..rest..")))
        val rule = LayerRule.ofOnion(parts, listOf(IgnoredLayerDependency("a.A", "b.B")), optionalLayers = true)
        assertEquals(
            listOf(
                "domainModels(..model.., ..shared..)",
                "applicationServices",
                "adapter(rest, ..rest..)",
                "whereLayer(domain model).mayOnlyBeAccessedByLayers(domain service, application service, adapter)",
                "whereLayer(rest adapter).mayNotBeAccessedByAnyLayer",
                "ignoreDependency(a.A, b.B)",
                "withOptionalLayers(true)",
            ),
            rule.dslLines(),
        )
        assertEquals(
            """
                Onion architecture consisting of (optional)
                domain models ('..model..', '..shared..')
                application services ()
                adapter 'rest' ('..rest..')
            """.trimIndent(),
            rule.archUnitDescription(),
        )
        assertEquals("Onion architecture consisting of", LayerRule.ofOnion(OnionParts(), emptyList(), optionalLayers = false).archUnitDescription())
        assertEquals("domainServices(..service..)", OnionParts(domainServices = listOf("..service..")).dslLines().single())
    }

    @Test
    fun aRawCallIsItsNameWithTheArgumentsItHas() {
        assertEquals("areInterfaces", dslCall("areInterfaces", emptyList()))
        assertEquals("resideInAnyPackage(..a.., ..b..)", dslCall("resideInAnyPackage", listOf("..a..", "..b..")))
    }

    private companion object {
        const val MAIN_SOURCES = "src/main/kotlin"
        const val GENERATOR = "io/github/archunitlens/rules/RuleDslText.kt"

        /**
         * Signs of code that renders rule IR nodes: a function that turns one of the four IR types into a `String`, and
         * the text that joins two nodes. The generator has both, so a second renderer that follows its shape has one too.
         */
        val RENDERERS = listOf(
            Regex("""fun\s+(PredicateExpr|ConditionExpr|MemberPredicateExpr|MemberConditionExpr)\.\w+\(\)\s*:\s*String"""),
            Regex("""\((\$\{[^}]*}|[$]left)\s+(AND|OR|\$\w+)\s+(\$\{[^}]*}|[$]right)\)"""),
        )
    }
}
