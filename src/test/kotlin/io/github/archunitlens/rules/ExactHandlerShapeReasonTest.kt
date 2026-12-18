package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path

/**
 * Pins, through discovery, whether each chain is live and otherwise its unsupported reason by value: chains with the
 * call names of a fixed rule shape that the shape rejects, chains next to those shapes, `noClasses()` chains whose
 * condition has no negation, annotation targets written without a package, and meta-annotation String targets that
 * name no class in every position.
 */
class ExactHandlerShapeReasonTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        // The rules name these classes without an import, which resolves only when the directory matches the package.
        listOf("Entity", "Aggregate", "Transient", "Internal").forEach { name ->
            myFixture.addFileToProject("com/example/reasons/$name.java", "package com.example.reasons; public @interface $name {}")
        }
        myFixture.addFileToProject("com/example/reasons/BaseRepository.java", "package com.example.reasons; public interface BaseRepository {}")
        myFixture.addFileToProject(
            "com/example/reasons/Util.java",
            "package com.example.reasons; public class Util { public static void reset() {} }",
        )
        listOf("DefaultMarker", "DefaultTransient").forEach { name ->
            myFixture.addFileToProject("$name.java", "public @interface $name {}")
        }
    }

    fun testExactHandlerShapesAndTheirNeighborsKeepTheirStatusAndReason() {
        myFixture.addFileToProject(
            "com/example/reasons/ExactHandlerShapeReasons.java",
            testData("archrules/exactHandlerShapeReasons.java"),
        )

        assertStatuses(
            mapOf(
                "dependency_invalid_source_identifier" to invalidPackageIdentifier("..domain..."),
                // The target reads a constant array as a selector does, which only a private array keeps constant.
                "dependency_target_package_field" to UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list 'INFRA_PACKAGES' is not private"),
                "suffix_field_reference" to UnsupportedReason.UnsupportedArgument("haveSimpleNameEndingWith", 0, "dynamic reference"),
                "suffix_invalid_identifier" to invalidPackageIdentifier("..svc..."),
                "forbidden_annotation_string_target" to LIVE,
                "forbidden_annotation_undotted_string" to UnsupportedReason.UnresolvedSymbol("beAnnotatedWith", "Entity"),
                "forbidden_annotation_unresolved_literal" to UnsupportedReason.UnresolvedSymbol("beAnnotatedWith", "com.example.missing.Entity"),
                "forbidden_annotation_annotation_selector" to LIVE,
                "exclusivity_helper_target" to UnsupportedReason.UnsupportedArgument("notBeAnnotatedWith", 0, "helper call"),
                "exclusivity_undotted_string" to UnsupportedReason.UnresolvedSymbol("notBeAnnotatedWith", "Transient"),
                "exclusivity_unresolved_dotted_string" to LIVE,
                "interface_naming_unresolved_string" to UnsupportedReason.UnresolvedSymbol("beAssignableTo", "com.example.missing.Base"),
                "interface_naming_unresolved_literal" to UnsupportedReason.UnresolvedSymbol("beAssignableTo", "com.example.missing.Base"),
                "class_meta_helper_target" to UnsupportedReason.UnsupportedArgument("notBeMetaAnnotatedWith", 0, "helper call"),
                "class_meta_two_arguments" to UnsupportedReason.InvalidArity("notBeMetaAnnotatedWith", "1", 2),
                "class_meta_unresolved_literal" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "com.example.missing.Proxy"),
                "class_meta_unresolved_string" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "com.example.missing.Proxy"),
                "class_meta_undotted_string" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "Internal"),
                "method_meta_helper_target" to UnsupportedReason.UnsupportedArgument("notBeMetaAnnotatedWith", 0, "helper call"),
                "method_meta_unresolved_string" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "com.example.missing.Proxy"),
                "code_access_with_package_selector" to LIVE,
                "code_access_with_any_package_selector" to LIVE,
                "code_access_with_unsupported_selector" to blockedBy("belongToAnyOf", 4, UnsupportedCallKind.UNKNOWN_METHOD),
                "code_access_with_invalid_selector_identifier" to invalidPackageIdentifier("..domain..."),
                "code_access_positive" to blockedBy("callMethod", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
                "code_access_mixed_condition" to blockedBy("beAnnotatedWith", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION),
                "code_access_array_owner" to UnsupportedReason.UnsupportedArgument("accessField", 0, "non-class owner"),
                "no_classes_assignable" to blockedBy("beAssignableTo", 4, UnsupportedCallKind.UNSUPPORTED_POLARITY),
                "no_classes_reside_in_package" to blockedBy("resideInAPackage", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
                "no_classes_reside_in_any_package" to blockedBy("resideInAnyPackage", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
                "convention_undotted_string" to UnsupportedReason.UnresolvedSymbol("notBeAnnotatedWith", "Transient"),
                "convention_meta_unresolved_string" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "com.example.missing.Proxy"),
                "convention_meta_helper_target" to UnsupportedReason.UnsupportedArgument("notBeMetaAnnotatedWith", 0, "helper call"),
                "missing_meta_class_condition_required" to missingMetaTarget("beMetaAnnotatedWith"),
                // A rule whose rows do not take a call is blocked by that call, before any argument of it is read.
                "missing_meta_class_condition_forbidden" to blockedBy("beMetaAnnotatedWith", 4, UnsupportedCallKind.UNSUPPORTED_POLARITY),
                "missing_meta_class_condition_combined" to blockedBy("orShould", 5, UnsupportedCallKind.UNSUPPORTED_COMBINATION),
                "missing_meta_class_predicate" to missingMetaTarget("areMetaAnnotatedWith"),
                "missing_meta_class_predicate_negated" to missingMetaTarget("areNotMetaAnnotatedWith"),
                "missing_meta_method_condition_required" to blockedBy("beMetaAnnotatedWith", 5, UnsupportedCallKind.UNSUPPORTED_POLARITY),
                "missing_meta_method_condition_forbidden" to missingMetaTarget("beMetaAnnotatedWith"),
                "missing_meta_method_predicate" to missingMetaTarget("areMetaAnnotatedWith"),
                "missing_meta_declaring_class_predicate" to missingMetaTarget("areMetaAnnotatedWith"),
                "missing_meta_field_condition" to missingMetaTarget("beMetaAnnotatedWith"),
                "missing_meta_constructor_condition" to blockedBy("notBeMetaAnnotatedWith", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
            ),
        )
    }

    /**
     * ArchUnit cannot read the meta-annotations of an annotation class that is not on the class path, so a meta-annotation
     * String target that names no class keeps every rule metadata-only, wherever the target is written (BUG-43).
     */
    private fun missingMetaTarget(methodName: String): UnsupportedReason = UnsupportedReason.UnresolvedSymbol(methodName, "com.example.missing.Proxy")

    private fun blockedBy(
        methodName: String,
        callIndex: Int,
        kind: UnsupportedCallKind,
    ): UnsupportedReason = UnsupportedReason.UnsupportedCall(methodName, callIndex, kind)

    /** A resolved class literal names its class by the binary name, which for the default package has no dot. */
    fun testAnnotationTargetsInTheDefaultPackage() {
        myFixture.addFileToProject("DefaultPackageShapeReasons.java", testData("archrules/defaultPackageShapeReasons.java"))

        assertStatuses(
            mapOf(
                "forbidden_default_package_annotation" to LIVE,
                "exclusivity_default_package_annotation" to LIVE,
                "class_meta_default_package_annotation" to LIVE,
                "convention_default_package_annotation" to LIVE,
            ),
        )
    }

    /** [expected] maps each rule to its reason, or to [LIVE]; every mismatch is reported at once. */
    private fun assertStatuses(expected: Map<String, UnsupportedReason?>) {
        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }
        assertEquals(expected.keys, discoveries.keys)
        val mismatches = expected.mapNotNull { (ruleName, expectedReason) ->
            val discovered = discoveries.getValue(ruleName)
            val actualReason = (discovered.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason
            val consistent = (discovered.liveRule != null) == (actualReason == null)
            "$ruleName: expected ${expectedReason ?: "live"}, actual ${actualReason ?: "live"}"
                .takeIf { actualReason != expectedReason || !consistent }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private fun invalidPackageIdentifier(identifier: String): UnsupportedReason = UnsupportedReason.UnsupportedArgument(
        "resideInAPackage",
        0,
        "invalid package identifier '$identifier': ${PackagePattern.invalidReason(identifier)}",
    )

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private companion object {
        val LIVE: UnsupportedReason? = null
    }
}
