package io.github.archunitlens.inspections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the pass and fail conditions of the ArchUnit oracle comparison without an IntelliJ fixture.
 */
class ArchUnitOracleComparisonTest {
    private val scenario = ArchUnitOracleComparison.parseVerdicts(
        listOf(
            "# ArchUnit oracle verdicts.",
            "# archunit=1.4.1 javac=21.0.11",
            "# scenario\trule\tclass\tviolated",
            "family/case\tno_dependency\tcom.example.Clean\tfalse",
            "family/case\tno_dependency\tcom.example.Dirty\ttrue",
            "family/case\tno_dependency\tcom.example.Dirty\$Inner\ttrue",
        ),
    ).scenarios.single()

    @Test
    fun parsesVerdictsWithTheirToolchain() {
        val verdicts = ArchUnitOracleComparison.parseVerdicts(
            listOf("# archunit=1.4.1 javac=21.0.11", "a/b\trule\tcom.example.A\ttrue", "a/c\trule\tcom.example.A\tfalse"),
        )

        assertEquals("archunit=1.4.1 javac=21.0.11", verdicts.toolchain)
        assertEquals(listOf("a/b", "a/c"), verdicts.scenarios.map { it.id })
        assertEquals(mapOf(RuleClass("rule", "com.example.A") to true), verdicts.scenarios.first().verdicts)
        assertEquals(setOf("no_dependency"), scenario.rules)
        assertEquals(setOf("com.example.Clean", "com.example.Dirty", "com.example.Dirty\$Inner"), scenario.classNames)
    }

    @Test
    fun parsesRulesThatSelectNoClass() {
        val scenarios = ArchUnitOracleComparison.parseVerdicts(
            listOf("a/b\trule\tcom.example.A\tfalse", "a/c\trule\tcom.example.A\tfalse", "empty-should\ta/c\trule"),
        ).scenarios

        assertEquals(listOf(emptySet(), setOf("rule")), scenarios.map { it.emptyShouldRules })
    }

    @Test
    fun parsesTheLayersThatAreEmpty() {
        val verdict = "a/b\trule\tcom.example.A\tfalse"
        val scenario = ArchUnitOracleComparison.parseVerdicts(
            listOf(verdict, "a/b\tother\tcom.example.A\tfalse", "empty-layer\ta/b\trule\t\"Web\"", "empty-layer\ta/b\trule\t\"Data access\""),
        ).scenarios.single()

        assertEquals(mapOf("rule" to setOf("Web", "Data access")), scenario.emptyLayers)
        assertThrows(IllegalArgumentException::class.java) { ArchUnitOracleComparison.parseVerdicts(listOf(verdict, "empty-layer\ta/b\trule\tWeb")) }
    }

    @Test
    fun parsesRuleDescriptionsAndViolationMessagesWithTheirEscapes() {
        val parsed = ArchUnitOracleComparison.parseVerdicts(
            listOf(
                "a/b\trule\tcom.example.A\ttrue",
                "a/b\trule\tcom.example.B\tfalse",
                "rule-description\ta/b\trule\t\"classes should be interfaces, because tab\\there\"",
                "violation-message\ta/b\trule\tcom.example.A\t\"Class <com.example.A> is not an interface in (A.java)\"",
                "violation-message\ta/b\trule\tcom.example.A\t\"line\\none \\\\ two\\r\"",
            ),
        ).scenarios.single()

        assertEquals(mapOf("rule" to "classes should be interfaces, because tab\there"), parsed.descriptions)
        assertEquals(
            mapOf(RuleClass("rule", "com.example.A") to listOf("Class <com.example.A> is not an interface in (A.java)", "line\none \\ two\r")),
            parsed.violationMessages,
        )
    }

    @Test
    fun parsesRulesThatArchUnitCannotEvaluate() {
        val scenarios = ArchUnitOracleComparison.parseVerdicts(
            listOf("a/b\trule\tcom.example.A\tfalse", "a/c\trule\tcom.example.A\tfalse", "rule-error\ta/c\trule\t\"no such class\""),
        ).scenarios

        assertEquals(listOf(emptyMap(), mapOf("rule" to "no such class")), scenarios.map { it.ruleErrors })
    }

    @Test
    fun rejectsMalformedDuplicateAndBadlyEscapedWordingLines() {
        val verdict = "a/b\trule\tcom.example.A\ttrue"
        listOf(
            listOf(verdict, "rule-description\ta/b\trule\tunquoted"),
            listOf(verdict, "rule-description\ta/b\t\t\"text\""),
            listOf(verdict, "rule-description\ta/b\trule\t\"one\"", "rule-description\ta/b\trule\t\"two\""),
            listOf(verdict, "rule-description\ta/b\trule\t\"bad \\q escape\""),
            listOf(verdict, "violation-message\ta/b\trule\t\"text\""),
            listOf(verdict, "violation-message\ta/b\trule\tcom.example.A\tunquoted"),
            listOf(verdict, "rule-error\ta/b\trule\tunquoted"),
            listOf(verdict, "rule-error\ta/b\trule\t\"one\"", "rule-error\ta/b\trule\t\"two\""),
        ).forEach { lines ->
            assertThrows(lines.toString(), IllegalArgumentException::class.java) { ArchUnitOracleComparison.parseVerdicts(lines) }
        }
    }

    @Test
    fun parsesPackageIdentifierResults() {
        val verdicts = ArchUnitOracleComparison.parseVerdicts(
            listOf(
                "a/b\trule\tcom.example.A\tfalse",
                "package-identifier\t\"..domain..\"\taccepted",
                "package-identifier\t\"\"\taccepted",
                "package-identifier\t\"com.(service\"\trejected\tUnclosed group",
            ),
        )

        assertEquals(mapOf("..domain.." to null, "" to null, "com.(service" to "Unclosed group"), verdicts.packageIdentifiers)
        assertEquals(listOf("a/b"), verdicts.scenarios.map { it.id })
        listOf(
            "package-identifier\t..domain..\taccepted",
            "package-identifier\t\"com.(service\"\trejected",
            "package-identifier\t\"x\"\tmaybe",
        ).forEach { line ->
            assertThrows(line, IllegalArgumentException::class.java) { ArchUnitOracleComparison.parseVerdicts(listOf(line)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ArchUnitOracleComparison.parseVerdicts(listOf("package-identifier\t\"x\"\taccepted", "package-identifier\t\"x\"\taccepted"))
        }
    }

    @Test
    fun parsesImportOptionResults() {
        val verdicts = ArchUnitOracleComparison.parseVerdicts(
            listOf(
                "import-option\t\"file:/p/target/test-classes/A.class\"\tDoNotIncludeTests\tfalse",
                "import-option\t\"file:/p/target/test-classes/A.class\"\tOnlyIncludeTests\ttrue",
            ),
        )

        assertEquals(
            mapOf("file:/p/target/test-classes/A.class" to mapOf("DoNotIncludeTests" to false, "OnlyIncludeTests" to true)),
            verdicts.importOptions,
        )
        listOf(
            listOf("import-option\tfile:/p/A.class\tDoNotIncludeTests\tfalse"),
            listOf("import-option\t\"file:/p/A.class\"\t\tfalse"),
            listOf("import-option\t\"file:/p/A.class\"\tDoNotIncludeTests\tmaybe"),
            listOf("import-option\t\"file:/p/A.class\"\tDoNotIncludeTests\ttrue", "import-option\t\"file:/p/A.class\"\tDoNotIncludeTests\ttrue"),
        ).forEach { lines ->
            assertThrows(lines.toString(), IllegalArgumentException::class.java) { ArchUnitOracleComparison.parseVerdicts(lines) }
        }
    }

    @Test
    fun parsesGeneratedPackageIdentifierResults() {
        val verdicts = ArchUnitOracleComparison.parseVerdicts(
            listOf(
                "generated-package-seed\t42",
                "generated-package-pattern\t0\t\"..a..\"\taccepted",
                "generated-package-match\t0\t\"x.a\"\ttrue",
                "generated-package-match\t0\t\"\"\tfalse",
                "generated-package-pattern\t1\t\"(\"\trejected\tUnclosed group",
            ),
        )

        assertEquals(42L, verdicts.generatedPackageSeed)
        assertEquals(
            listOf(
                GeneratedPackagePattern(0, "..a..", null, mapOf("x.a" to true, "" to false)),
                GeneratedPackagePattern(1, "(", "Unclosed group", emptyMap()),
            ),
            verdicts.generatedPackagePatterns,
        )
        listOf(
            listOf("generated-package-pattern\t1\t\"a\"\taccepted"),
            listOf("generated-package-pattern\t0\ta\taccepted"),
            listOf("generated-package-match\t0\t\"a\"\ttrue"),
            listOf("generated-package-pattern\t0\t\"(\"\trejected\tdetail", "generated-package-match\t0\t\"a\"\ttrue"),
            listOf("generated-package-pattern\t0\t\"a\"\taccepted", "generated-package-match\t0\t\"a\"\tmaybe"),
            listOf("generated-package-pattern\t0\t\"a\"\taccepted", "generated-package-match\t0\t\"a\"\ttrue", "generated-package-match\t0\t\"a\"\ttrue"),
            listOf("generated-package-seed\tx"),
        ).forEach { lines ->
            assertThrows(lines.toString(), IllegalArgumentException::class.java) { ArchUnitOracleComparison.parseVerdicts(lines) }
        }
    }

    @Test
    fun rejectsMalformedAndDuplicateVerdictLines() {
        assertThrows(IllegalArgumentException::class.java) {
            ArchUnitOracleComparison.parseVerdicts(listOf("a/b\trule\tcom.example.A\tmaybe"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ArchUnitOracleComparison.parseVerdicts(listOf("a/b\trule\tcom.example.A\ttrue", "a/b\trule\tcom.example.A\tfalse"))
        }
    }

    @Test
    fun agreeingVerdictsProduceNoDifference() {
        val lens = setOf(RuleClass("no_dependency", "com.example.Dirty"), RuleClass("no_dependency", "com.example.Dirty\$Inner"))

        assertTrue(ArchUnitOracleComparison.differences(scenario, lens).isEmpty())
        assertTrue(ArchUnitOracleComparison.failures(scenario, emptySet(), emptyList()).isEmpty())
    }

    @Test
    fun classifiesFalsePositivesAndFalseNegatives() {
        val lens = setOf(
            RuleClass("no_dependency", "com.example.Clean"),
            RuleClass("no_dependency", "com.example.Dirty"),
            RuleClass("no_dependency", "com.example.Dirty<T>"),
        )

        assertEquals(
            setOf(
                difference("com.example.Clean", OracleDifferenceKind.LENS_ONLY),
                difference("com.example.Dirty<T>", OracleDifferenceKind.LENS_ONLY),
                difference("com.example.Dirty\$Inner", OracleDifferenceKind.ARCHUNIT_ONLY),
            ),
            ArchUnitOracleComparison.differences(scenario, lens),
        )
    }

    @Test
    fun listedDifferencePassesAndUnlistedDifferenceFails() {
        val listed = difference("com.example.Clean", OracleDifferenceKind.LENS_ONLY)
        val unlisted = difference("com.example.Dirty\$Inner", OracleDifferenceKind.ARCHUNIT_ONLY)
        val known = listOf(KnownOracleDifference(listed, "documented"))

        assertTrue(ArchUnitOracleComparison.failures(scenario, setOf(listed), known).isEmpty())

        val failure = ArchUnitOracleComparison.failures(scenario, setOf(listed, unlisted), known).single()
        assertTrue(failure, failure.startsWith("Unlisted difference: ArchUnit reports a violation, ArchUnit Lens is silent."))
        assertTrue(failure, failure.contains("family/case | no_dependency | com.example.Dirty\$Inner | archunit-only | <one-line reason>"))
    }

    @Test
    fun listedDifferenceThatNoLongerOccursFails() {
        val fixed = difference("com.example.Clean", OracleDifferenceKind.LENS_ONLY)
        val known = listOf(KnownOracleDifference(fixed, "documented"))

        val failure = ArchUnitOracleComparison.failures(scenario, emptySet(), known).single()

        assertTrue(failure, failure.startsWith("Stale known difference"))
        assertTrue(failure, failure.contains(fixed.toEntry()))
    }

    @Test
    fun listedDifferenceOfTheOppositeKindDoesNotCoverTheActualOne() {
        val actual = difference("com.example.Dirty", OracleDifferenceKind.ARCHUNIT_ONLY)
        val known = listOf(KnownOracleDifference(actual.copy(kind = OracleDifferenceKind.LENS_ONLY), "documented"))

        val failures = ArchUnitOracleComparison.failures(scenario, setOf(actual), known)

        assertEquals(listOf("Unlisted difference", "Stale known difference"), failures.map { it.substringBefore(':') })
    }

    @Test
    fun knownDifferencesOfOtherScenariosAreIgnoredButReportedAsOrphansWhenTheScenarioIsMissing() {
        val elsewhere = OracleDifference("family/removed", "rule", "com.example.A", OracleDifferenceKind.LENS_ONLY)
        val known = listOf(KnownOracleDifference(elsewhere, "documented"))

        assertTrue(ArchUnitOracleComparison.failures(scenario, emptySet(), known).isEmpty())
        assertEquals(listOf(elsewhere), ArchUnitOracleComparison.orphans(known, setOf("family/case")))
        assertTrue(ArchUnitOracleComparison.orphans(known, setOf("family/case", "family/removed")).isEmpty())
    }

    @Test
    fun parsesKnownDifferencesAndSkipsCommentsAndBlankLines() {
        val known = ArchUnitOracleComparison.parseKnownDifferences(
            listOf(
                "# scenario | rule | class | difference | reason",
                "",
                "family/case | no_dependency | com.example.Dirty\$Inner | archunit-only | #133: a | b",
                "family/case|no_dependency|com.example.Clean|lens-only|reason",
            ),
        )

        assertEquals(
            listOf(
                KnownOracleDifference(difference("com.example.Dirty\$Inner", OracleDifferenceKind.ARCHUNIT_ONLY), "#133: a | b"),
                KnownOracleDifference(difference("com.example.Clean", OracleDifferenceKind.LENS_ONLY), "reason"),
            ),
            known,
        )
    }

    @Test
    fun rejectsKnownDifferencesWithoutReasonWithUnknownKindOrListedTwice() {
        listOf(
            listOf("family/case | no_dependency | com.example.Clean | lens-only"),
            listOf("family/case | no_dependency | com.example.Clean | lens-only | "),
            listOf("family/case | no_dependency | com.example.Clean | sometimes | reason"),
            listOf(
                "family/case | no_dependency | com.example.Clean | lens-only | reason",
                "family/case | no_dependency | com.example.Clean | archunit-only | other reason",
            ),
        ).forEach { lines ->
            assertThrows(lines.toString(), IllegalArgumentException::class.java) {
                ArchUnitOracleComparison.parseKnownDifferences(lines)
            }
        }
    }

    @Test
    fun findsTheSwitchMapClassAsTheNumberedClassOfTheTopLevelClassWithoutSource() {
        val compiled = setOf(
            "com.example.Outer",
            "com.example.Outer\$1",
            "com.example.Outer\$2",
            "com.example.Outer\$1Local",
            "com.example.Outer\$Inner",
            "com.example.Outer\$Inner\$1",
            "com.example.Outer2",
        )
        val sources = setOf("com.example.Outer", "com.example.Outer\$1", "com.example.Outer\$1Local", "com.example.Outer\$Inner")

        assertEquals("com.example.Outer\$2", ArchUnitOracleComparison.switchMapClass("com.example.Outer", compiled, sources))
        // Every numbered class has a source, as without an enum switch: there is no switch map class.
        assertNull(ArchUnitOracleComparison.switchMapClass("com.example.Outer", compiled - "com.example.Outer\$2", sources))
        assertThrows(IllegalArgumentException::class.java) {
            ArchUnitOracleComparison.switchMapClass("com.example.Outer", compiled + "com.example.Outer\$3", sources)
        }
    }

    private fun difference(
        className: String,
        kind: OracleDifferenceKind,
    ) = OracleDifference("family/case", "no_dependency", className, kind)
}
