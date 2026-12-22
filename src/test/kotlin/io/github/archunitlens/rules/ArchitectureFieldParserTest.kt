package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.JavaPsiFacade
import io.github.archunitlens.rules.UnsupportedCallKind.UNSUPPORTED_METHOD
import io.github.archunitlens.testing.addJavaFileAtPackagePath

/** Which `@ArchTest` fields of the types `LayeredArchitecture` and `OnionArchitecture` are evaluated. */
class ArchitectureFieldParserTest : LayerRuleParserTestCase() {
    /**
     * `Architectures` declares its own rule types, which a field may name instead of `ArchRule` when its chain begins with
     * the entry point of that type and has that type to its end, and when nothing else uses the field. Any other chain does not compile, such as one that ends with
     * `because(...)` or `allowEmptyShould(...)`, which return `ArchRule`, and stays a field of an `ArchRule` subtype. Since
     * ArchUnit 1.3.0, the `because(...)` of an onion architecture returns its own type.
     */
    fun testAFieldMayDeclareTheRuleTypesOfArchitectures() {
        val file = rulesFile(
            """
                static final com.tngtech.archunit.library.Architectures.LayeredArchitecture layered = $TWO_LAYERS;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.LayeredArchitecture typed = $TWO_LAYERS;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion = $ONION;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion_with_reason = $ONION.domainModels("..a..").as("Onion").because("r");
                @ArchTest static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion_with_empty_should = $ONION.allowEmptyShould(true);
                @ArchTest static final com.tngtech.archunit.library.Architectures.OnionArchitecture layered_onion = $TWO_LAYERS;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion_not_read = $ONION.ensureAllClassesAreContainedInArchitecture();
                @ArchTest static final ArchRule onion_rule = $ONION.domainModels("..a..").allowEmptyShould(true);
                @ArchTest static final com.tngtech.archunit.lang.syntax.elements.ClassesShouldConjunction subtype = com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes().should().bePublic();
                @ArchTest static final LayeredArchitecture project_type = null;
                @ArchTest static com.tngtech.archunit.library.Architectures.LayeredArchitecture not_final = $TWO_LAYERS;
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture reference = layered;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.LayeredArchitecture parenthesized = ($TWO_LAYERS);
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture other_architecture = com.tngtech.archunit.library.Architectures.onionArchitecture();
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture class_rule = $NO_CLASSES_RULE;
                @ArchTest static final com.tngtech.archunit.library.Architectures.OnionArchitecture onion_class_rule = $NO_CLASSES_RULE;
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture not_initialized;
                @ArchTest private static final com.tngtech.archunit.library.Architectures.LayeredArchitecture described = $TWO_LAYERS.as("Layers");
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture with_reason = $TWO_LAYERS.because("r");
                @ArchTest static final com.tngtech.archunit.library.Architectures.LayeredArchitecture with_empty_should = $TWO_LAYERS.allowEmptyShould(true);
                @ArchTest static final ArchRule rule_with_reason = $TWO_LAYERS.because("r").allowEmptyShould(true);
                @ArchTest static final ArchRule live_control = $NO_CLASSES_RULE;
            """.trimIndent(),
            LAYERED_IMPORT,
            "interface LayeredArchitecture extends ArchRule {}",
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to checkNotNull(ArchRuleParser.discover(it)) }
        assertEquals(
            mapOf(
                "typed" to null,
                "onion" to null,
                "onion_with_reason" to null,
                "onion_with_empty_should" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "layered_onion" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "onion_not_read" to call("ensureAllClassesAreContainedInArchitecture", 1, UNSUPPORTED_METHOD),
                "onion_rule" to null,
                "subtype" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "project_type" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "not_final" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.NOT_FINAL),
                "reference" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "parenthesized" to null,
                "other_architecture" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "class_rule" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "onion_class_rule" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "not_initialized" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "described" to null,
                "with_reason" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "with_empty_should" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE),
                "rule_with_reason" to null,
                "live_control" to null,
            ),
            discoveries.mapValues { (_, rule) -> rule.unsupportedReason() },
        )
        assertEquals(
            setOf("typed", "onion", "onion_with_reason", "onion_rule", "parenthesized", "described", "rule_with_reason", "live_control"),
            discoveries.filterValues { it.liveRule != null }.keys,
        )
    }

    /**
     * The calls of the rule types of `Architectures` change the object of the field, or share its layers with the copy that they
     * return, whichever code makes them. A field of such a type is evaluated only when it is `private` and nothing else uses it;
     * the rule of the code that uses it begins with no entry point and is not evaluated either.
     */
    fun testAnArchitectureFieldThatOtherCodeCanChangeIsNotEvaluated() {
        val layeredType = "com.tngtech.archunit.library.Architectures.LayeredArchitecture"
        val onionType = "com.tngtech.archunit.library.Architectures.OnionArchitecture"
        val onion = "$ONION.domainModels(\"..model..\").adapter(\"web\", \"..web..\").withOptionalLayers(true)"
        val file = rulesFile(
            """
                @ArchTest static final $onionType onion = $onion;
                @ArchTest static final ArchRule tolerant = onion.ignoreDependency("com.example.model.Order", "com.example.web.Page");
                @ArchTest private static final $onionType copied_onion = $onion;
                @ArchTest static final ArchRule tolerant_copy = copied_onion.as("copy").ignoreDependency("com.example.model.Order", "com.example.web.Page");
                @ArchTest private static final $layeredType layered = $TWO_LAYERS;
                @ArchTest static final ArchRule redefined = Rules.layered.layer("Web").definedBy("..other..");
                @ArchTest private static final $onionType aliased = $onion;
                @ArchTest static final ArchRule alias = aliased;
                @ArchTest private static final $onionType passed = $onion;
                static { change(passed); }
                static void change($onionType architecture) { architecture.withOptionalLayers(false); }
                @ArchTest private static final $onionType returned = $onion;
                static $onionType shared() { return returned; }
                @ArchTest static final ArchRule from_a_helper = shared().adapter("web", "..other..");
                @ArchTest private static final $onionType used_by_a_nested_class = $onion;
                static class Nested { static { used_by_a_nested_class.domainModels("..other.."); } }
                @ArchTest private static final $onionType maybe_used = $onion;
                static { Missing.maybe_used.domainModels("..other.."); }
                @ArchTest static void in_a_local_variable(com.tngtech.archunit.core.domain.JavaClasses classes) {
                    $onionType architecture = $onion; architecture.ignoreDependency("a.A", "b.B"); architecture.check(classes);
                }

                @ArchTest static final $onionType not_private = $onion;
                @ArchTest protected static final $layeredType not_private_layers = $TWO_LAYERS;

                @ArchTest private static final $onionType unused = $onion;
                @ArchTest private static final $layeredType unused_layers = $TWO_LAYERS;
                @ArchTest private static final $onionType same_name = $onion;
                static void same_name(String[] same_name) { same_name.clone(); same_name(null); }
                @ArchTest static final ArchRule rule = $onion;
                @ArchTest static final ArchRule used_rule = $onion;
                static ArchRule copy() { return used_rule; }
            """.trimIndent(),
            LAYERED_IMPORT,
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to checkNotNull(ArchRuleParser.discover(it)) }

        val shared = UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE)
        assertEquals(
            mapOf(
                "onion" to shared,
                "tolerant" to UnsupportedReason.UnsupportedEntryPoint("ignoreDependency"),
                "copied_onion" to shared,
                "tolerant_copy" to UnsupportedReason.UnsupportedEntryPoint("as"),
                "layered" to shared,
                "redefined" to UnsupportedReason.UnsupportedEntryPoint("layer"),
                "aliased" to shared,
                "alias" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.REFERENCE_INITIALIZER),
                "passed" to shared,
                "returned" to shared,
                "from_a_helper" to UnsupportedReason.UnsupportedEntryPoint("shared"),
                "used_by_a_nested_class" to shared,
                "maybe_used" to shared,
                "in_a_local_variable" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_TEST_METHOD),
                "not_private" to shared,
                "not_private_layers" to shared,
                "unused" to null,
                "unused_layers" to null,
                "same_name" to null,
                "rule" to null,
                "used_rule" to null,
            ),
            discoveries.mapValues { (_, rule) -> rule.unsupportedReason() },
        )
        assertEquals(
            setOf("unused", "unused_layers", "same_name", "rule", "used_rule"),
            discoveries.filterValues { it.liveRule != null }.keys,
        )
    }

    /**
     * An annotation processor such as Lombok writes code that no reference in the file shows: `@Getter` gives a `private static`
     * field a getter that other classes can call. Only the annotations of ArchUnit and of `java.lang` are known to do nothing.
     * The same annotations change nothing for a field declared as `ArchRule`.
     */
    fun testAnArchitectureFieldWhoseAnnotationMayGenerateCodeIsNotEvaluated() {
        myFixture.addJavaFileAtPackagePath("Getter.java", "package lombok; public @interface Getter {}")
        myFixture.addJavaFileAtPackagePath("Data.java", "package lombok; public @interface Data {}")
        myFixture.addJavaFileAtPackagePath("ArchTag.java", "package com.tngtech.archunit.junit; public @interface ArchTag { String value(); }")
        myFixture.addJavaFileAtPackagePath("Marked.java", "package com.example; public @interface Marked {}")
        val layeredType = "com.tngtech.archunit.library.Architectures.LayeredArchitecture"
        val onionType = "com.tngtech.archunit.library.Architectures.OnionArchitecture"
        val onion = "$ONION.domainModels(\"..model..\").adapter(\"web\", \"..web..\").withOptionalLayers(true)"
        val file = rulesFile(
            """
                @ArchTest @lombok.Getter private static final $onionType getter = $onion;
                @lombok.Getter @ArchTest private static final $layeredType layered_getter = $TWO_LAYERS;
                @ArchTest @missing.Getter private static final $onionType unresolved = $onion;
                @ArchTest @Missing private static final $onionType unresolved_simple_name = $onion;
                @ArchTest @Marked private static final $onionType of_the_project = $onion;
                @ArchTest @Deprecated @lombok.Getter private static final $onionType second_annotation = $onion;

                @ArchTest private static final $onionType control = $onion;
                @com.tngtech.archunit.junit.ArchTest private static final $layeredType layered_control = $TWO_LAYERS;
                @ArchTest @com.tngtech.archunit.junit.ArchTag("onion") @Deprecated @SuppressWarnings("unused") private static final $onionType harmless = $onion;
                @ArchTest @lombok.Getter private static final ArchRule rule = $onion;
            """.trimIndent(),
            LAYERED_IMPORT,
            "@lombok.Data @Missing class Generated { @ArchTest private static final $onionType static_field = $onion; @ArchTest private final $onionType instance_field = $onion; }",
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to checkNotNull(ArchRuleParser.discover(it)) }

        val shared = UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE)
        assertEquals(
            mapOf(
                "getter" to shared,
                "layered_getter" to shared,
                "unresolved" to shared,
                "unresolved_simple_name" to shared,
                "of_the_project" to shared,
                "second_annotation" to shared,
                "control" to null,
                "layered_control" to null,
                "harmless" to null,
                "rule" to null,
                // Lombok writes an accessor for an annotation of the class only for an instance field, which is never evaluated.
                "static_field" to null,
                "instance_field" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.NOT_STATIC),
            ),
            discoveries.mapValues { (_, rule) -> rule.unsupportedReason() },
        )
        assertEquals(
            setOf("control", "layered_control", "harmless", "rule", "static_field"),
            discoveries.filterValues { it.liveRule != null }.keys,
        )
    }

    /** An unresolved `@ArchTest` marks a `private` architecture field as it marks an `ArchRule` field: it is known by its import. */
    fun testAnUnresolvedArchTestKeepsAnArchitectureFieldEvaluated() {
        val onionType = "com.tngtech.archunit.library.Architectures.OnionArchitecture"
        val file = rulesFile(
            """
                @ArchTest private static final $onionType typed = $ONION.domainModels("..model..");
                @ArchTest @lombok.Getter private static final $onionType getter = $ONION.domainModels("..model..");
                @ArchTest static final ArchRule rule = $ONION.domainModels("..model..");
            """.trimIndent(),
            LAYERED_IMPORT,
        )
        val archTest = checkNotNull(JavaPsiFacade.getInstance(project).findClass(ARCH_TEST_FQN, file.resolveScope))
        WriteCommandAction.runWriteCommandAction(project) { archTest.containingFile.delete() }
        assertNull(JavaPsiFacade.getInstance(project).findClass(ARCH_TEST_FQN, file.resolveScope))

        val scan = ArchRuleSourceFinder.scanFile(file)
        assertEquals(listOf("typed", "rule"), scan.sources.map { it.ruleName })
        assertTrue(scan.sources.all { it is ArchRuleSource })
        assertEquals(1, scan.unresolvedAnnotationMembers)
    }

    /** The members of a class that `ArchTests.in(...)` includes are read where they are declared, so the same fields are evaluated. */
    fun testAnIncludedArchitectureFieldFollowsTheSameRule() {
        myFixture.addFileToProject(
            "com/tngtech/archunit/junit/ArchTests.java",
            "package com.tngtech.archunit.junit; public final class ArchTests { public static ArchTests in(Class<?> definition) { return null; } }",
        )
        val type = "com.tngtech.archunit.library.Architectures.OnionArchitecture"
        myFixture.addFileToProject(
            "com/example/SharedRules.java",
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                class SharedRules {
                    @ArchTest static final $type reachable = $ONION.domainModels("..model..");
                    @ArchTest private static final $type unused = $ONION.domainModels("..model..");
                }
            """.trimIndent(),
        )
        rulesFile("@ArchTest static final com.tngtech.archunit.junit.ArchTests included = com.tngtech.archunit.junit.ArchTests.in(SharedRules.class);", "")

        val rules = project.service<ArchRuleProjectService>().discoveries().filter { it.id.declaringClass == "com.example.SharedRules" }

        assertEquals(
            mapOf("reachable" to UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.SHARED_ARCHITECTURE), "unused" to null),
            rules.associate { it.ruleName to it.unsupportedReason() },
        )
        assertEquals("The test class that includes them runs both", listOf(1, 1), rules.map { it.executionPaths.size })
    }

    private companion object {
        const val NO_CLASSES_RULE = "com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses().should().dependOnClassesThat().resideInAPackage(\"..web..\")"
    }
}
