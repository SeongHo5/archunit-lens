package io.github.archunitlens.rules

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations

/**
 * Rule models compile their package identifiers and throw for identifiers that ArchUnit rejects, and discovery has
 * no per-rule isolation. Every rule shape that takes package identifiers must therefore validate them before it
 * builds a model, so a new unvalidated construction path fails here instead of breaking discovery of every rule.
 */
class PackageIdentifierDiscoveryContractTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/com/example/Service.java",
            "package com.example; public @interface Service {}",
        )
    }

    fun testEveryPackageRuleShapeIsLiveForAValidIdentifier() {
        val sources = discoverRules("..service.*")

        SHAPES.forEach { shape ->
            val discovered = sources.getValue(shape.ruleName)
            assertEquals(shape.ruleName, SupportStatus.Supported, discovered.descriptor.supportStatus)
            assertNotNull(shape.ruleName, discovered.liveRule)
        }
    }

    fun testDiscoveryKeepsEveryPackageRuleShapeMetadataOnlyForInvalidIdentifiers() {
        INVALID_IDENTIFIERS.forEach { identifier ->
            val detail = PackagePattern.invalidReason(identifier)
            assertNotNull("ArchUnit 1.4.1 rejects '$identifier'", detail)
            val sources = discoverRules(identifier)

            SHAPES.forEach { shape ->
                val case = "'$identifier' in ${shape.ruleName}"
                val discovered = sources.getValue(shape.ruleName)
                assertNull(case, discovered.liveRule)
                assertEquals(
                    case,
                    SupportStatus.Unsupported(
                        UnsupportedReason.UnsupportedArgument(
                            shape.methodName,
                            shape.position,
                            "invalid package identifier '$identifier': $detail",
                        ),
                    ),
                    discovered.descriptor.supportStatus,
                )
            }
        }
    }

    private fun discoverRules(identifier: String): Map<String, DiscoveredArchRule> {
        val file = myFixture.configureByText("ArchitectureRules.java", rulesFile(identifier))
        val sources = ArchRuleSourceFinder.findInFile(file)
        assertEquals(identifier, SHAPES.map { it.ruleName }.toSet(), sources.map { it.ruleName }.toSet())
        return sources.associate { source ->
            val discovered = try {
                ArchRuleParser.discover(source)
            } catch (exception: RuntimeException) {
                throw AssertionError("Discovery of '$identifier' in ${source.ruleName} must not throw", exception)
            }
            source.ruleName to (discovered ?: error("'$identifier' in ${source.ruleName} was not discovered"))
        }
    }

    private fun rulesFile(identifier: String): String = buildString {
        appendLine("import com.tngtech.archunit.junit.ArchTest;")
        appendLine("import com.tngtech.archunit.lang.ArchRule;")
        listOf("classes", "constructors", "methods", "noClasses", "noFields").forEach { entryPoint ->
            appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.$entryPoint;")
        }
        appendLine("class ArchitectureRules {")
        SHAPES.forEach { shape ->
            shape.declarations(identifier).forEach { appendLine("    $it") }
        }
        appendLine("}")
    }

    private class PackageRuleShape(
        val ruleName: String,
        val methodName: String,
        val position: Int,
        val supportingDeclarations: (String) -> List<String> = { emptyList() },
        val initializer: (String) -> String,
    ) {
        fun declarations(identifier: String): List<String> = supportingDeclarations(identifier) +
            "@ArchTest static final ArchRule $ruleName = ${initializer(identifier)};"
    }

    private companion object {
        val INVALID_IDENTIFIERS = listOf(
            "...",
            "com...service",
            "com.**.service",
            "com.(..).service",
            "[]",
            "com.[].service",
            "com.[service]",
            "com.service|impl",
            "com.(a|[b|c])",
            "com.ex-ample",
            "(",
            "com.(service",
            "com.service)",
            "com.[a|b",
        )

        val SHAPES = listOf(
            PackageRuleShape("dependency_source", "resideInAPackage", 0) { id ->
                "noClasses().that().resideInAPackage(\"$id\").should().dependOnClassesThat().resideInAPackage(\"..infrastructure..\")"
            },
            PackageRuleShape("dependency_source_list", "resideInAnyPackage", 1) { id ->
                "noClasses().that().resideInAnyPackage(\"..domain..\", \"$id\").should()" +
                    ".dependOnClassesThat().resideInAPackage(\"..infrastructure..\")"
            },
            PackageRuleShape("dependency_target", "resideInAPackage", 0) { id ->
                "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().resideInAPackage(\"$id\")"
            },
            PackageRuleShape("dependency_target_list", "resideInAnyPackage", 1) { id ->
                "noClasses().that().resideInAPackage(\"..domain..\").should()" +
                    ".dependOnClassesThat().resideInAnyPackage(\"..infrastructure..\", \"$id\")"
            },
            PackageRuleShape("class_suffix", "resideInAPackage", 0) { id ->
                "classes().that().resideInAPackage(\"$id\").should().haveSimpleNameEndingWith(\"Service\")"
            },
            PackageRuleShape("forbidden_annotation", "resideInAPackage", 0) { id ->
                "noClasses().that().resideInAPackage(\"$id\").should().beAnnotatedWith(com.example.Service.class)"
            },
            PackageRuleShape("class_predicate", "resideInAPackage", 0) { id ->
                "classes().that().resideInAPackage(\"$id\").should().beInterfaces()"
            },
            PackageRuleShape("class_predicate_list", "resideInAnyPackage", 1) { id ->
                "classes().that().resideInAnyPackage(\"..util..\", \"$id\").should().beInterfaces()"
            },
            PackageRuleShape("class_predicate_compound", "resideInAPackage", 0) { id ->
                "classes().that().areNotEnums().and().resideInAPackage(\"$id\").should().beInterfaces()"
            },
            PackageRuleShape("class_condition", "resideInAPackage", 0) { id ->
                "classes().that().areInterfaces().should().resideInAPackage(\"$id\")"
            },
            PackageRuleShape("class_condition_list", "resideInAnyPackage", 1) { id ->
                "classes().that().areInterfaces().should().resideInAnyPackage(\"..util..\", \"$id\")"
            },
            PackageRuleShape("class_condition_compound", "resideInAPackage", 0) { id ->
                "classes().that().areInterfaces().should().beInterfaces().andShould().resideInAPackage(\"$id\")"
            },
            PackageRuleShape(
                "class_package_array",
                "resideInAnyPackage",
                0,
                supportingDeclarations = { id -> listOf("private static final String[] PACKAGES = {\"..util..\", \"$id\"};") },
            ) { "classes().that().resideInAnyPackage(PACKAGES).should().beInterfaces()" },
            PackageRuleShape("method_declaring_class", "resideInAPackage", 0) { id ->
                "methods().that().areDeclaredInClassesThat().resideInAPackage(\"$id\").should().beStatic()"
            },
            PackageRuleShape("method_declaring_class_list", "resideInAnyPackage", 1) { id ->
                "methods().that().areDeclaredInClassesThat().resideInAnyPackage(\"..util..\", \"$id\").should().beStatic()"
            },
            PackageRuleShape("constructor_declaring_class", "resideInAPackage", 0) { id ->
                "constructors().that().areDeclaredInClassesThat().resideInAPackage(\"$id\").should().bePrivate()"
            },
            PackageRuleShape("field_declaring_class", "resideInAPackage", 0) { id ->
                "noFields().that().areDeclaredInClassesThat().resideInAPackage(\"$id\").should().bePublic()"
            },
        )
    }
}
