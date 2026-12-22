package io.github.archunitlens.inspections

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.runWriteAction
import com.intellij.openapi.components.service
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiExpression
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiSwitchBlock
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.util.ClassUtil
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchUnitWordingSamples
import io.github.archunitlens.rules.KnownBlindSpots
import io.github.archunitlens.rules.LAYER_CHAIN_METHODS
import io.github.archunitlens.rules.LayerConventionRule
import io.github.archunitlens.rules.LayerRule
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedDeclarationShape
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.archUnitDescription
import io.github.archunitlens.rules.dslLines
import io.github.archunitlens.rules.evaluator.LayerRuleEvaluator
import io.github.archunitlens.testing.ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.testing.COMPARED_ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.testing.RealJdkProjectDescriptor
import io.github.archunitlens.testing.addArchUnitArchitecturesDeclaration
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.oracleArchUnitJar
import io.github.archunitlens.testing.registerTestJdk
import io.github.archunitlens.testing.withJarLibrary
import io.github.archunitlens.testing.withSdk
import java.io.File
import java.nio.file.Path

/**
 * Differential test that uses real ArchUnit as the oracle for ArchUnit Lens verdicts.
 *
 * The `generateArchUnitOracleVerdicts` Gradle task compiles every scenario under
 * `src/test/testData/archunitOracle/scenarios` with javac and evaluates its rules with ArchUnit. This test
 * puts the same sources into an IntelliJ fixture, derives `(rule, class, violated)` facts from the inspection
 * highlights, and fails for every difference that `known-differences.txt` does not list, as well as for
 * every listed difference that no longer occurs. The verdicts are those of the baseline javac, and for a scenario that
 * needs a newer one, those of the newest javac of the matrix with a module SDK of that version.
 *
 * A warning counts for the class around it in the source. A warning on the selector of an enum `switch` counts for the
 * synthetic switch map class of its top-level class as well, which javac compiles without a source and whose
 * dependencies on the enum ArchUnit reports for that class ([switchMapClass]).
 */
class ArchUnitOracleDifferentialTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitArchitecturesDeclaration()
        javaSources(corpus.resolve("support")).forEach(::addToFixture)
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testLensVerdictsMatchArchUnitExceptKnownDifferences() {
        val verdicts = oracleVerdicts()
        val newerJavacScenarios = newerJavacScenarios(verdicts)
        val known = knownDifferences()
        assertFalse("The ArchUnit oracle produced no verdicts", verdicts.scenarios.isEmpty())
        fun failuresOf(scenarios: List<OracleScenario>): List<Pair<String, List<String>>> = scenarios.mapNotNull { scenario ->
            scenarioFailures(scenario, known).takeIf { it.isNotEmpty() }?.let { scenario.id to it }
        }
        val failures = failuresOf(verdicts.scenarios) + module.withSdk(testJdk(NEWEST_JAVAC)) { failuresOf(newerJavacScenarios) }
        val orphans = ArchUnitOracleComparison.orphans(known, (verdicts.scenarios + newerJavacScenarios).mapTo(mutableSetOf()) { it.id })

        if (failures.isEmpty() && orphans.isEmpty()) return
        fail(
            buildString {
                appendLine("The ArchUnit oracle comparison (${verdicts.toolchain}) failed for ${failures.size} scenario(s).")
                failures.forEach { (scenario, messages) ->
                    appendLine("\nScenario $scenario:")
                    messages.forEach { appendLine("  $it") }
                }
                if (orphans.isNotEmpty()) {
                    appendLine("\n${ArchUnitOracleComparison.KNOWN_DIFFERENCES_FILE} names scenarios that do not exist:")
                    orphans.forEach { appendLine("    ${it.toEntry()}") }
                }
            },
        )
    }

    /**
     * Pins ArchUnit's wording (#180): for every live rule of every scenario whose nodes all have ArchUnit wording, the rule
     * description that ArchUnit Lens derives ([archUnitDescription], followed by `, because <reason>` for a rule with a
     * reason) is the one ArchUnit reports, and every form of a node that has wording ([ArchUnitWordingSamples]) occurs in
     * at least one such rule, so no wording is shown that the oracle did not confirm.
     */
    fun testArchUnitWordingMatchesTheRuleDescriptionsOfTheOracle() {
        val failures = mutableListOf<String>()
        val pinned = mutableSetOf<String>()
        var worded = 0
        var notWorded = 0
        oracleVerdicts().scenarios.forEach { scenario ->
            withScenarioSources(scenario) {
                project.service<ArchRuleProjectService>().discoveries().filter { it.ruleName in scenario.rules }.forEach { discovery ->
                    val rule = discovery.liveRule ?: return@forEach
                    val description = rule.archUnitDescription()
                    if (description == null) {
                        notWorded++
                        return@forEach
                    }
                    worded++
                    val lens = description + rule.reason?.let { ", because $it" }.orEmpty()
                    val archUnit = scenario.descriptions[discovery.ruleName]
                    if (lens == archUnit) {
                        pinned += ArchUnitWordingSamples.keysOf(rule)
                    } else {
                        failures += "${scenario.id} ${discovery.ruleName}:\n    ArchUnit Lens: $lens\n    ArchUnit:      $archUnit"
                    }
                }
            }
        }
        val unpinned = ArchUnitWordingSamples.wordedKeys() - pinned

        println("ArchUnit wording: $worded rules compared with the oracle, $notWorded rules without ArchUnit wording")
        assertTrue("ArchUnit wording differs from the oracle:\n${failures.joinToString("\n")}", failures.isEmpty())
        assertTrue(
            "No oracle rule pins the ArchUnit wording of these forms; add a corpus rule or return null for them: ${unpinned.sorted()}",
            unpinned.isEmpty(),
        )
    }

    /**
     * ArchUnit fails a `theClass(...)` or `noClass(...)` rule as a whole when the class is not imported (#159): it blames no
     * class, and ArchUnit Lens, which cannot tell what the test imports, warns about none.
     */
    fun testRuleOfAClassThatIsNotImportedBlamesNoClass() {
        val scenarios = oracleVerdicts().scenarios.filter { it.ruleErrors.isNotEmpty() }
        assertEquals(
            mapOf("classPolarity/singleClass" to mapOf("not_imported" to "JavaClasses do not contain JavaClass of type java.lang.String")),
            scenarios.associate { it.id to it.ruleErrors },
        )
        val scenario = scenarios.single()
        val violations = lensViolationsOf(listOf(scenario.id), mapOf(scenario.id to scenario)).getValue(scenario.id)
        assertFalse(scenario.verdicts.any { (verdict, violated) -> violated && verdict.rule == "not_imported" })
        assertFalse(violations.any { it.rule == "not_imported" })
        assertTrue("Control: the same rule of an imported class", RuleClass("order_is_an_interface", "com.example.single.Order") in violations)
    }

    /**
     * The Rule Overview tells the user about the class that javac generates exactly for the class rules that ArchUnit
     * reports it for (#159), whose selector and condition read its facts ([KnownBlindSpots]).
     */
    fun testAClassRuleListsTheGeneratedClassExactlyWhenArchUnitReportsIt() {
        val scenario = oracleVerdicts().scenarios.single { it.id == "classPolarity/generatedClasses" }
        val reported = listOf("Switching$1", "AssertingPort$1").map { name ->
            scenario.verdicts.filter { (verdict, violated) -> violated && verdict.className == "com.example.generatedclass.$name" }.keys.mapTo(sortedSetOf()) { it.rule }
        }.distinct().single()
        val listed = sortedSetOf<String>()
        withScenarioSources(scenario) {
            project.service<ArchRuleProjectService>().discoveries().filter { discovery ->
                KnownBlindSpots.of(checkNotNull(discovery.liveRule)).any { it.descriptionKey == "blindSpot.generatedClass" }
            }.mapTo(listed) { it.ruleName }
        }

        assertEquals(reported, listed)
        assertTrue("Control: a rule that the class satisfies", (scenario.rules - listed).isNotEmpty())
    }

    /**
     * The layer rules of the corpus (#168) confirm the wording of every DSL method of a layer rule that ArchUnit's description
     * mentions, and each rule of the scenarios for the constraints, the considered dependencies, and the settings has both a
     * violating and a passing class, so that comparing its verdicts means something.
     */
    fun testLayerRulesOfTheOracleCoverTheirMethodsAndBothVerdicts() {
        val described = mutableSetOf<String>()
        val failures = mutableListOf<String>()
        layerScenarios().forEach { scenario ->
            layerRulesOf(scenario).forEach { (name, rule) ->
                if (rule.describedAs == null) described += describedMethods(rule.layerRule)
                val verdicts = scenario.verdicts.filterKeys { it.rule == name }.values.toSet()
                if (scenario.id in LAYER_RULE_CONTROLS && verdicts != setOf(true, false)) {
                    failures += "${scenario.id} $name: ArchUnit gives every class the verdict $verdicts"
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        assertEquals("The DSL methods that a rule description of the oracle confirms", LAYER_CHAIN_METHODS.map { it.name }.toSet() - "ignoreDependency", described)
    }

    /**
     * ArchUnit fails a rule for a layer that contains no class, which Lens lists as a blind spot instead of a warning. The
     * layers that ArchUnit reports are those that are empty and that neither `optionalLayer(...)` nor the last
     * `withOptionalLayers(...)` or `allowEmptyShould(...)` makes optional ([LayerRule.optionalLayers]).
     */
    fun testEmptyLayersOfTheOracleAreTheOnesThatAreNotOptional() {
        val failures = mutableListOf<String>()
        val reported = mutableSetOf<Boolean>()
        layerScenarios().forEach { scenario ->
            layerRulesOf(scenario).forEach { (name, rule) ->
                val packages = scenario.classNames.map { it.substringBeforeLast('.', "") }.filter(rule.analyzeScope::includes).toSet()
                val layers = rule.layerRule.layers
                val filled = packages.flatMapTo(mutableSetOf()) { LayerRuleEvaluator.placeOf(rule.layerRule, it).layers }
                val lens = if (rule.layerRule.optionalLayers) emptySet() else layers.filter { !it.optional && it.name !in filled }.mapTo(mutableSetOf()) { it.name }
                val archUnit = scenario.emptyLayers[name].orEmpty()
                if (lens != archUnit) failures += "${scenario.id} $name: ArchUnit reports the empty layers $archUnit, the layer rule tells $lens"
                val blindSpots = KnownBlindSpots.of(rule).map { it.descriptionKey }
                layers.filter { it.name in archUnit }.forEach { layer ->
                    val expected = if (layer.patterns.isEmpty()) "blindSpot.partWithoutPackages" else "blindSpot.emptyLayer"
                    if (expected !in blindSpots) failures += "${scenario.id} $name: the empty layer '${layer.name}' is no blind spot of the rule: $blindSpots"
                }
                if (layers.any { it.name !in filled }) reported += archUnit.isNotEmpty()
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        assertEquals("The oracle needs an empty layer that ArchUnit reports and one that it accepts", setOf(true, false), reported)
    }

    private fun layerScenarios(): List<OracleScenario> = LAYER_RULE_FAMILIES.flatMap { family ->
        oracleVerdicts().scenarios.filter { it.id.startsWith(family) }.also { assertFalse(family, it.isEmpty()) }
    }

    /** The rules of [scenario], each of which must be a live layer rule. */
    private fun layerRulesOf(scenario: OracleScenario): Map<String, LayerConventionRule> = withScenarioSources(scenario) {
        val rules = project.service<ArchRuleProjectService>().discoveries().associate { it.ruleName to (it.liveRule as? LayerConventionRule) }
        assertEquals(scenario.id, scenario.rules, rules.keys.toSortedSet())
        rules.mapValues { (name, rule) -> checkNotNull(rule) { "${scenario.id} $name is not a live layer rule" } }
    }

    /**
     * The DSL methods that the rule description of [rule] has words for; ArchUnit leaves the ignored dependencies out, and the
     * constraints that it derives from the parts of an onion rule.
     */
    private fun describedMethods(rule: LayerRule): Set<String> = buildSet {
        val described = rule.copy(optionalLayers = rule.describedAsOptional, constraints = rule.constraints.takeIf { rule.onionParts == null }.orEmpty())
        described.dslLines().filterNot { it.startsWith("ignoreDependency") }.forEach { line ->
            LAYER_CHAIN_METHODS.map { it.name }.filterTo(this) { name -> line.split('.', '(').any { it == name } }
        }
    }

    /**
     * The Rule Overview tells the user about every member of the known differences that ArchUnit reports and Lens does not
     * evaluate (#159): each such entry of a member rule belongs to a blind spot of its rule ([KnownBlindSpots]), whose
     * generated member the reason of the entry names. A private constructor of a local class is no blind spot: Lens
     * withholds its verdict.
     */
    fun testEveryKnownMissOfAMemberRuleIsABlindSpotOfTheRule() {
        val scenarios = oracleVerdicts().scenarios.associateBy { it.id }
        val misses = knownDifferences().filter { it.difference.scenario.startsWith("memberSubject/") && "a private constructor of a" !in it.reason }
        val described = mutableSetOf<String>()
        val failures = mutableListOf<String>()
        misses.groupBy { it.difference.scenario }.forEach { (id, entries) ->
            withScenarioSources(scenarios.getValue(id)) {
                val rules = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }
                entries.forEach { entry ->
                    val expected = checkNotNull(BLIND_SPOTS_BY_REASON.firstOrNull { (text, _) -> text in entry.reason }) {
                        "No blind spot is known for the reason of ${entry.difference.toEntry()}"
                    }.second
                    described += expected
                    val listed = KnownBlindSpots.of(checkNotNull(rules.getValue(entry.difference.rule).liveRule)).map { it.descriptionKey }
                    if (expected !in listed) failures += "${entry.difference.toEntry()}: expected $expected, listed $listed"
                }
            }
        }

        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        val memberBlindSpots = KnownBlindSpots.TABLE.filter { it.members.isNotEmpty() }.mapTo(mutableSetOf()) { it.descriptionKey }
        assertEquals("The oracle confirms every member blind spot", memberBlindSpots, described)
    }

    /**
     * ArchUnit evaluates a rule after every field of its class is initialized, and the calls of an `Architectures` rule change
     * the object of the field or share its layers (#168). A rule that other code changes that way has other verdicts than its
     * initializer, which the rule named `..._alone` repeats, so Lens only lists it. It does so for every use of such a field,
     * also for one that changes nothing, and for a field that other files can use. The verdicts of the rules that Lens
     * evaluates are compared like those of any scenario.
     */
    fun testARuleThatOtherCodeCanChangeIsOnlyListed() {
        val scenario = verdictsOfEveryRule().scenarios.single { it.id == SHARED_ARCHITECTURE_SCENARIO }
        val shared = UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE)
        val expected = mapOf(
            "onion_alone" to ("Order" to null),
            "onion_that_nothing_uses" to ("Order" to null),
            "onion_that_another_field_relaxes" to ("" to shared),
            "relaxes_an_onion" to ("" to UnsupportedReason.UnsupportedEntryPoint("ignoreDependency")),
            "onion_that_a_copy_relaxes" to ("" to shared),
            "relaxes_a_copy" to ("" to UnsupportedReason.UnsupportedEntryPoint("as")),
            "onion_that_another_field_redefines" to ("Report" to shared),
            "redefines_an_adapter" to ("Report" to UnsupportedReason.UnsupportedEntryPoint("adapter")),
            "onion_that_a_method_relaxes" to ("" to shared),
            "layers_alone" to ("Order" to null),
            "layers_that_nothing_uses" to ("Order" to null),
            "layers_that_other_files_can_use" to ("Order" to shared),
            "layers_that_another_field_redefines" to ("Report" to shared),
            "redefines_a_layer" to ("Report" to UnsupportedReason.UnsupportedEntryPoint("layer")),
            "layers_that_another_field_copies" to ("Order" to shared),
            "relaxes_a_copy_of_the_layers" to ("" to UnsupportedReason.UnsupportedEntryPoint("ignoreDependency")),
        )

        val reasons = withScenarioSources(scenario) {
            project.service<ArchRuleProjectService>().discoveries().associate { it.ruleName to (it.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason }
        }
        val actual = scenario.rules.associateWith { rule ->
            val violating = scenario.verdicts.filter { (verdict, violated) -> violated && verdict.rule == rule }.keys
            violating.joinToString { it.className.substringAfterLast('.') } to reasons[rule]
        }

        assertEquals(expected.toSortedMap().toString(), actual.toSortedMap().toString())
        assertEquals("The rules left out of the comparison", expected.filterValues { (_, reason) -> reason != null }.keys, METADATA_ONLY_RULES.getValue(scenario.id))
    }

    /**
     * Each class of a layer rule that ArchUnit reports and Lens does not (#168) belongs to a blind spot that the Rule Overview
     * lists for the rule, unless a number that javac assigns decides it (#165) and Lens withholds the verdict.
     */
    fun testEveryKnownMissOfALayerRuleIsABlindSpotOfTheRule() {
        val scenarios = oracleVerdicts().scenarios.associateBy { it.id }
        val described = mutableSetOf<String>()
        val failures = mutableListOf<String>()
        val misses = knownDifferences().filter { entry -> LAYER_RULE_FAMILIES.any { entry.difference.scenario.startsWith(it) } && !entry.reason.startsWith("#165: ") }
        misses.groupBy { it.difference.scenario }.forEach { (id, entries) ->
            val rules = layerRulesOf(scenarios.getValue(id))
            entries.forEach { entry ->
                val expected = checkNotNull(LAYER_BLIND_SPOTS_BY_REASON.firstOrNull { (text, _) -> text in entry.reason }) {
                    "No blind spot is known for the reason of ${entry.difference.toEntry()}"
                }.second
                described += expected
                val listed = KnownBlindSpots.of(rules.getValue(entry.difference.rule)).map { it.descriptionKey }
                if (expected !in listed) failures += "${entry.difference.toEntry()}: expected $expected, listed $listed"
            }
        }

        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        assertEquals("The oracle confirms each of them", LAYER_BLIND_SPOTS_BY_REASON.mapTo(mutableSetOf()) { it.second }, described)
    }

    /** Positive control: without its entry on the list, a known difference must fail its scenario. */
    fun testKnownDifferenceFailsItsScenarioOnceRemovedFromTheList() {
        val known = knownDifferences()
        // Nothing is left to control once every difference is fixed and the list is empty.
        val removed = known.firstOrNull() ?: return
        val scenario = oracleVerdicts().scenarios.single { it.id == removed.difference.scenario }

        val failures = scenarioFailures(scenario, known - removed)

        assertEquals(failures.toString(), 1, failures.size)
        assertTrue(failures.single(), failures.single().startsWith("Unlisted difference"))
        assertTrue(failures.single(), failures.single().contains(removed.difference.toEntry()))
    }

    /**
     * Pins which javac version ArchUnit Lens agrees with for every row of the version table. Lens reads the javac version
     * from the module SDK (#142), so each row is evaluated once per javac version, with a module SDK that reports that
     * version, and compared with the oracle verdict of that version.
     */
    fun testLensMatchesTheJavacVersionsListedInTheVersionTable() {
        val table = JavacMatrix.parseTable(versionTableFile.readLines())
        val scenarios = oracleVerdicts().scenarios.associateBy { it.id }
        val lensViolationsByJavac = JavacMatrix.VERSIONS.associateWith { version ->
            module.withSdk(testJdk(version)) { lensViolationsOf(table.map { it.scenario }.distinct(), scenarios) }
        }

        val failures = JavacMatrix.lensMatchFailures(table, lensViolationsByJavac)

        println("ArchUnit Lens against the javac versions of $JAVAC_MATRIX_TABLE:\n${JavacMatrix.summary(table)}")
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        val partiallyMatched = table.any { it.lensMatchesJavac.isNotEmpty() && it.lensMatchesJavac.size < JavacMatrix.VERSIONS.size }
        assertTrue("$JAVAC_MATRIX_TABLE must hold a row that Lens matches for some javac versions only", partiallyMatched)
        val followed = table.any { it.isVersionDependent && it.lensMatchesJavac == JavacMatrix.VERSIONS.toSet() }
        assertTrue("$JAVAC_MATRIX_TABLE must hold a version-dependent row that Lens matches for every javac version", followed)
    }

    /**
     * Pins which ArchUnit release ArchUnit Lens agrees with for every row of the ArchUnit version table (#142): each row
     * is evaluated with the JAR of the reference and of the compared release as the module's ArchUnit library.
     */
    fun testLensMatchesTheArchUnitVersionsListedInTheVersionTable() {
        val table = ArchUnitVersionMatrix.parseTable(archUnitVersionTableFile.readLines())
        val scenarios = oracleVerdicts().scenarios.associateBy { it.id }
        val jars = mapOf(
            ArchUnitRelease.REFERENCE to oracleArchUnitJar(ARCHUNIT_JAR_PROPERTY),
            ArchUnitRelease.COMPARED to oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY),
        )
        val lensViolationsByRelease = ArchUnitRelease.entries.associateWith { release ->
            module.withJarLibrary(testRootDisposable, "ArchUnit", jars.getValue(release)) {
                lensViolationsOf(table.map { it.scenario }.distinct(), scenarios)
            }
        }

        val failures = ArchUnitVersionMatrix.lensMatchFailures(table, lensViolationsByRelease)

        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        val followed = table.any { it.isVersionDependent && it.lensMatches == ArchUnitRelease.entries.toSet() }
        assertTrue("${ArchUnitVersionMatrix.VERSION_TABLE_FILE} must hold a version-dependent row that Lens matches for both releases", followed)
    }

    private fun lensViolationsOf(
        ids: List<String>,
        scenarios: Map<String, OracleScenario>,
    ): Map<String, Set<RuleClass>> = ids.associateWith { id ->
        val (violations, harnessProblems) = lensVerdicts(checkNotNull(scenarios[id]) { "$id is not an oracle scenario" })
        assertTrue("$id: $harnessProblems", harnessProblems.isEmpty())
        violations
    }

    private fun scenarioFailures(
        scenario: OracleScenario,
        known: List<KnownOracleDifference>,
    ): List<String> {
        val (lensViolations, harnessProblems) = lensVerdicts(scenario)
        if (harnessProblems.isNotEmpty()) return harnessProblems

        val differences = ArchUnitOracleComparison.differences(scenario, lensViolations)
        return ArchUnitOracleComparison.failures(scenario, differences, known)
    }

    /**
     * Returns the `(rule, class)` pairs ArchUnit Lens warns about for the sources of [scenario], and the problems
     * that make that result incomparable with the oracle verdicts.
     */
    private fun lensVerdicts(scenario: OracleScenario): Pair<Set<RuleClass>, List<String>> {
        val added = mutableListOf<VirtualFile>()
        try {
            val sources = javaSources(scenariosRoot.resolve(scenario.id))
            val (ruleSources, targetSources) = sources.partition { it.name == RULES_FILE_NAME }
            ruleSources.forEach { added += addToFixture(it) }
            val targets = targetSources.map { addToFixture(it).also(added::add) }

            val harnessProblems = mutableListOf<String>()
            val liveRules = project.service<ArchRuleProjectService>().discoveries()
                .filter { it.liveRule != null }
                .mapTo(sortedSetOf()) { it.ruleName }
            if (liveRules != scenario.rules) {
                harnessProblems += "ArchUnit evaluated the rules ${scenario.rules}, but ArchUnit Lens supports $liveRules. " +
                    "Only rules that ArchUnit Lens reports as supported can be compared."
            }
            val lensViolations = targets.flatMapTo(mutableSetOf()) { lensViolations(scenario, it, harnessProblems) }
            (scenario.emptyShouldRules - lensViolations.mapTo(mutableSetOf()) { it.rule }).forEach { rule ->
                harnessProblems += "Rule $rule selects no class in ArchUnit and ArchUnit Lens reports nothing for it, " +
                    "so the scenario compares nothing. Check the that() clause of the rule."
            }
            return lensViolations to harnessProblems
        } finally {
            runWriteAction { added.forEach { it.delete(this) } }
        }
    }

    /** Derives the `(rule, class)` pairs ArchUnit Lens warns about from the highlights of [target]. */
    private fun lensViolations(
        scenario: OracleScenario,
        target: VirtualFile,
        harnessProblems: MutableList<String>,
    ): Set<RuleClass> {
        myFixture.configureFromExistingVirtualFile(target)
        val file = myFixture.file as PsiJavaFile
        val violations = mutableSetOf<RuleClass>()
        myFixture.checkedHighlighting().forEach { info ->
            val description = info.description.orEmpty()
            if (info.severity == HighlightSeverity.ERROR) {
                harnessProblems += "${target.name} does not compile in the fixture although javac accepted it: $description"
            }
            val rules = violatedRuleNames(description) ?: return@forEach
            if (rules.any { it !in scenario.rules }) {
                harnessProblems += "${target.name}: warning of a rule outside the scenario: $description"
                return@forEach
            }
            // The warning on the selector of an enum switch says so when only the generated class has the violation.
            val onlySwitchMapClass = SWITCH_MAP_CLASS_LINE in description
            (if (onlySwitchMapClass) emptyList() else file.blamedClassNames(info.startOffset)).forEach { className ->
                // A type parameter is a class for PSI only, so it never has a compiled counterpart.
                if (className !in scenario.classNames && TYPE_PARAMETER_MARKER !in className) {
                    harnessProblems += "${target.name}: warning of ${rules.joinToString()} in $className, which javac did not compile to a class"
                }
                rules.forEach { rule -> violations += RuleClass(rule, className) }
            }
            val switchMapClass = file.switchMapClass(info.startOffset, info.endOffset, scenario)
            if (switchMapClass != null) {
                rules.forEach { rule -> violations += RuleClass(rule, switchMapClass) }
            } else if (onlySwitchMapClass) {
                harnessProblems += "${target.name}: warning about a switch map class that javac did not write: $description"
            }
        }
        return violations
    }

    /**
     * Names the synthetic switch map class of the enum `switch` whose selector a warning from [start] to [end]
     * highlights, or null when the warning highlights no such selector or javac compiled no switch map.
     *
     * javac reads `ordinal()` of the selector in the class that holds the `switch`, through the array of a switch map
     * class (`Outer$1`) that it generates once per top-level class, in the same package, and whose initializer calls
     * `values()` and `ordinal()` of the enum. ArchUnit reports that class as an origin of its own. It has no source, so
     * ArchUnit Lens reports its dependencies on the selector of the `switch`, together with those of the class that holds it.
     */
    private fun PsiJavaFile.switchMapClass(
        start: Int,
        end: Int,
        scenario: OracleScenario,
    ): String? {
        val selector = generateSequence(findElementAt(start)) { it.parent }
            .takeWhile { it !is PsiFile && it.textRange.startOffset >= start && it.textRange.endOffset <= end }
            .lastOrNull() as? PsiExpression ?: return null
        val block = selector.parent as? PsiSwitchBlock ?: return null
        if (block.expression !== selector || selector.textRange.endOffset != end) return null
        if ((selector.type as? PsiClassType)?.resolve()?.isEnum != true) return null
        val topLevel = PsiTreeUtil.getTopmostParentOfType(block, PsiClass::class.java) ?: return null
        val sourceClasses = (PsiTreeUtil.findChildrenOfType(topLevel, PsiClass::class.java) + topLevel)
            .filterNot { it is PsiTypeParameter }
            .mapTo(mutableSetOf()) { it.oracleName() }
        return ArchUnitOracleComparison.switchMapClass(topLevel.oracleName(), scenario.classNames, sourceClasses)
    }

    /**
     * Names the classes a warning at [offset] is attributed to: the innermost class around it that
     * [isBlamedFor] the warning, or every top-level class of the file for a warning outside of all classes,
     * such as one on an import.
     */
    private fun PsiJavaFile.blamedClassNames(offset: Int): List<String> {
        val element = findElementAt(offset)
        val enclosing = element?.let { leaf ->
            generateSequence(PsiTreeUtil.getParentOfType(leaf, PsiClass::class.java, false)) {
                PsiTreeUtil.getParentOfType(it, PsiClass::class.java, true)
            }.firstOrNull { it.isBlamedFor(leaf) }
        }
        if (enclosing != null) return listOf(enclosing.oracleName())
        return classes.map { it.oracleName() }.ifEmpty { listOf("$packageName.${name.removeSuffix(".java")}") }
    }

    /**
     * Tells whether a warning at [element], which this class encloses in PSI, is attributed to this class.
     *
     * A type parameter is a class for PSI. Only a warning on its name is attributed to it; a warning inside
     * its bounds belongs to the class that declares it, as in bytecode. The arguments of an anonymous class
     * creation, `new Base(args) { }`, are part of the anonymous class in PSI, but javac evaluates them in the
     * enclosing code, so a warning inside them belongs to the class around the anonymous class.
     */
    private fun PsiClass.isBlamedFor(element: PsiElement): Boolean = when (this) {
        is PsiTypeParameter -> element.parent === this
        is PsiAnonymousClass -> !PsiTreeUtil.isAncestor(argumentList, element, false)
        else -> true
    }

    private fun PsiClass.oracleName(): String {
        // ClassUtil numbers a member of a local or anonymous class like a local class (Outer$1Local$1Member).
        val outer = containingClass
        if (outer != null && this !is PsiTypeParameter) return "${outer.oracleName()}$$name"
        if (this !is PsiTypeParameter) return checkNotNull(ClassUtil.getBinaryClassName(this)) { "No binary name for $this" }
        val owner = owner
        val ownerName = if (owner is PsiMethod) "${owner.containingClass?.oracleName()}.${owner.name}" else (owner as PsiClass).oracleName()
        return "$ownerName$TYPE_PARAMETER_MARKER$name>"
    }

    /** Runs [action] with the sources of [scenario] in the fixture, and removes them again. */
    private fun <T> withScenarioSources(
        scenario: OracleScenario,
        action: () -> T,
    ): T {
        val added = javaSources(scenariosRoot.resolve(scenario.id)).map(::addToFixture)
        try {
            return action()
        } finally {
            runWriteAction { added.forEach { it.delete(this) } }
        }
    }

    /** Adds [source] to the fixture at the path its package declaration implies, as javac sees it. */
    private fun addToFixture(source: File): VirtualFile {
        val text = source.readText()
        val packageName = (PsiFileFactory.getInstance(project).createFileFromText(source.name, JavaFileType.INSTANCE, text) as PsiJavaFile)
            .packageName
        val directory = if (packageName.isEmpty()) "" else packageName.replace('.', '/') + "/"
        return myFixture.addFileToProject(directory + source.name, text).virtualFile
    }

    private fun testJdk(javac: Int): Sdk = registerTestJdk(testRootDisposable, "JDK $javac (test)", "java version \"$javac.0.1\"")

    /**
     * The scenarios that the baseline javac does not compile, with the verdicts of the newest javac of the matrix, which
     * must compile every scenario.
     */
    private fun newerJavacScenarios(baseline: OracleVerdicts): List<OracleScenario> {
        val scenarios = oracleVerdicts("$VERDICTS_PROPERTY.javac$NEWEST_JAVAC").scenarios.filter { it.id in baseline.skippedScenarios }
        assertEquals("javac $NEWEST_JAVAC must compile every scenario", baseline.skippedScenarios, scenarios.mapTo(sortedSetOf()) { it.id })
        return scenarios
    }

    /** The verdicts of the rules that ArchUnit Lens evaluates: those of [METADATA_ONLY_RULES] are left out. */
    private fun oracleVerdicts(property: String = VERDICTS_PROPERTY): OracleVerdicts {
        val verdicts = verdictsOfEveryRule(property)
        return verdicts.copy(
            scenarios = verdicts.scenarios.map { scenario ->
                val metadataOnly = METADATA_ONLY_RULES[scenario.id] ?: return@map scenario
                scenario.copy(verdicts = scenario.verdicts.filterKeys { it.rule !in metadataOnly })
            },
        )
    }

    private fun verdictsOfEveryRule(property: String = VERDICTS_PROPERTY): OracleVerdicts {
        val path = checkNotNull(System.getProperty(property)) {
            "System property $property is not set. Run this test through Gradle: ./gradlew test"
        }
        return ArchUnitOracleComparison.parseVerdicts(File(path).readLines())
    }

    private fun knownDifferences(): List<KnownOracleDifference> = ArchUnitOracleComparison.parseKnownDifferences(
        corpus.resolve(ArchUnitOracleComparison.KNOWN_DIFFERENCES_FILE).readLines(),
    )

    private fun javaSources(directory: File): List<File> = directory.walkTopDown()
        .filter { it.isFile && it.extension == "java" }
        .sortedBy { it.path }
        .toList()
}

private const val VERDICTS_PROPERTY = "archunitlens.oracle.verdicts"
private const val RULES_FILE_NAME = "ArchitectureRules.java"
private const val TYPE_PARAMETER_MARKER = "<"
private const val JAVAC_MATRIX_TABLE = JavacMatrix.VERSION_TABLE_FILE
private val NEWEST_JAVAC = JavacMatrix.VERSIONS.max()

/** The start of the line that a warning has when only the class that javac writes for an enum `switch` violates the rule. */
private const val SWITCH_MAP_CLASS_LINE = "The class that javac generates for this switch, "

private const val SHARED_ARCHITECTURE_SCENARIO = "sharedArchitecture/fields"

/**
 * The rules of the corpus that ArchUnit Lens must not evaluate, by scenario. A scenario fails when Lens evaluates one of them
 * or warns about it, and `testARuleThatOtherCodeCanChangeIsOnlyListed` compares the reason of each.
 */
private val METADATA_ONLY_RULES = mapOf(
    SHARED_ARCHITECTURE_SCENARIO to setOf(
        "onion_that_another_field_relaxes",
        "relaxes_an_onion",
        "onion_that_a_copy_relaxes",
        "relaxes_a_copy",
        "onion_that_another_field_redefines",
        "redefines_an_adapter",
        "onion_that_a_method_relaxes",
        "layers_that_other_files_can_use",
        "layers_that_another_field_redefines",
        "redefines_a_layer",
        "layers_that_another_field_copies",
        "relaxes_a_copy_of_the_layers",
    ),
)

/** The scenarios of `layeredArchitecture()` and of `onionArchitecture()` rules. */
private val LAYER_RULE_FAMILIES = listOf("layerRule/", "onionRule/")

/** The scenarios in which every layer rule must have a violating and a passing class. */
private val LAYER_RULE_CONTROLS = setOf(
    "layerRule/scopes",
    "layerRule/settings",
    "onionRule/parts",
    "onionRule/overlappingParts",
    "onionRule/settings",
    "onionRule/restrictedScope",
    "onionRule/targets",
)

/** The text that the reason of a known difference of a layer rule has for each blind spot; the first match counts. */
private val LAYER_BLIND_SPOTS_BY_REASON = listOf(
    "the test does not import the class" to "blindSpot.unimportedOrigin",
    "synthetic class" to "blindSpot.generatedClass",
    "boxes the value" to "blindSpot.generatedJdkCalls",
    "of an assert statement" to "blindSpot.generatedJdkCalls",
    "javac writes java.lang." to "blindSpot.implicitJdkTypes",
)

/** The text that the reason of a known difference of a member rule has for each blind spot; the first match counts. */
private val BLIND_SPOTS_BY_REASON = listOf(
    "enum switch" to "blindSpot.enumSwitchClass",
    "static initializer" to "blindSpot.staticInitializer",
    "\$assertionsDisabled" to "blindSpot.assertField",
    "\$values()" to "blindSpot.enumValuesMethod",
    "\$VALUES" to "blindSpot.enumValuesField",
    "val\$" to "blindSpot.capturedVariableField",
    "this\$0" to "blindSpot.enclosingInstanceField",
    "bridge method" to "blindSpot.bridgeMethod",
    "\$deserializeLambda\$" to "blindSpot.deserializeLambda",
    "enum constant body" to "blindSpot.enumConstantBodyConstructor",
)

private val corpus: File = Path.of("src/test/testData/archunitOracle").toFile()
private val scenariosRoot: File = corpus.resolve("scenarios")
