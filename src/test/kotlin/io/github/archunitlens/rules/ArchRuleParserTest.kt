package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path

class ArchRuleParserTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/org/springframework/stereotype/Service.java",
            "package org.springframework.stereotype; public @interface Service {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/Service.java",
            "package com.example; public @interface Service {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/QueryMapper.java",
            "package com.example; public interface QueryMapper {}",
        )
        // Interface naming resolves its beAssignableTo target at parse time.
        myFixture.addFileToProject(
            "src/test/java/com/example/Mapper.java",
            "package com.example; public interface Mapper {}",
        )
        myFixture.addFileToProject(
            "src/test/java/java/lang/Throwable.java",
            "package java.lang; public class Throwable { public void printStackTrace() {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/java/lang/System.java",
            "package java.lang; public final class System { public static Object out; public static Object err; }",
        )
        myFixture.addFileToProject(
            "src/test/java/org/slf4j/Logger.java",
            "package org.slf4j; public interface Logger {}",
        )
        myFixture.addFileToProject(
            "src/test/java/java/util/List.java",
            "package java.util; public interface List<E> {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/springframework/data/domain/Pageable.java",
            "package org.springframework.data.domain; public interface Pageable {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/springframework/data/domain/PageImpl.java",
            "package org.springframework.data.domain; public class PageImpl<T> {}",
        )
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.addFileToProject(
            "src/test/java/com/example/Value.java",
            "package com.example; public @interface Value {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/QueryModel.java",
            "package com.example; public interface QueryModel {}",
        )
    }

    fun testArchIgnoreOmitsFieldAndDeclaringClassRulesButKeepsActiveSiblings() {
        addArchIgnoreAnnotation()
        val sources = ArchRuleSourceFinder.findInFile(configureJava(testData("archIgnore/Rules.java")))
        // Members of an @ArchIgnore class stay found, flagged, because a test class that inherits or includes them
        // still runs them; project discovery leaves them out when nothing else runs them.
        assertEquals(listOf("active_sibling", "active_nested"), sources.filterNot { it.declaringClassIgnored }.map { it.ruleName })
        assertEquals(listOf("ignored_class", "ignored_nested"), sources.filter { it.declaringClassIgnored }.map { it.ruleName })
        assertTrue(sources.all { ArchRuleParser.discover(it)?.liveRule != null })
        val service = project.service<ArchRuleProjectService>()
        assertEquals(listOf("active_sibling", "active_nested"), service.discoveries().map { it.ruleName })
        // Two fields carry @ArchIgnore themselves and two belong to an @ArchIgnore class that no test class runs.
        assertEquals(4, service.scanMetrics().archIgnoredMembers)
        assertEquals(2, service.scanMetrics().archRuleSources)
    }

    fun testArchIgnoreDoesNotDisableRulesForUnrelatedOrShadowedAnnotations() {
        addArchIgnoreAnnotation()
        myFixture.addFileToProject("src/test/java/com/example/fake/ArchIgnore.java", testData("archIgnore/UnrelatedArchIgnore.java"))
        val sources = ArchRuleSourceFinder.findInFile(configureJava(testData("archIgnore/UnrelatedRules.java")))
        assertEquals(listOf("active_unrelated", "active_shadowed"), sources.map { it.ruleName })
        assertTrue(sources.all { ArchRuleParser.discover(it)?.liveRule != null })
    }

    private fun addArchIgnoreAnnotation() {
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchIgnore.java",
            testData("archIgnore/ArchIgnore.java"),
        )
    }

    fun testParsesPackageDependencyBanRule() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )

        val ban = checkNotNull(rule.asDependencyRule) { "Not a package dependency ban: $rule" }
        assertEquals("domain_should_not_depend_on_infrastructure", ban.ruleName)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), ban.predicate)
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            ban.condition,
        )
        assertEquals(RulePolarity.NEGATIVE, ban.polarity)
    }

    fun testParsesPackageDependencyBanRuleWithAnyPackageOnSourceAndTarget() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule application_should_not_depend_on_adapters =
                            noClasses()
                                    .that()
                                    .resideInAnyPackage("..application..", "..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAnyPackage("..adapter..", "..infrastructure..");
                }
            """.trimIndent(),
        )

        assertNotNull(rule.asDependencyRule)
        assertEquals(listOf("..application..", "..domain.."), rule.selectorPackagePatterns)
        assertEquals(listOf("..adapter..", "..infrastructure.."), rule.dependencyTargetPackagePatterns)
    }

    fun testParsesClassNameSuffixRule() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controller_classes_should_end_with_controller =
                            classes()
                                    .that()
                                    .resideInAPackage("..controller..")
                                    .should()
                                    .haveSimpleNameEndingWith("Controller");
                }
            """.trimIndent(),
        )

        rule as ClassConventionRule
        assertEquals("controller_classes_should_end_with_controller", rule.ruleName)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..controller..")), rule.predicate)
        assertEquals(ConditionExpr.HaveSimpleNameEndingWith("Controller", required = true), rule.condition)
        assertEquals(RulePolarity.POSITIVE, rule.polarity)
    }

    fun testParsesForbiddenAnnotationRuleWithQualifiedImport() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import org.springframework.stereotype.Service;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_be_service =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .beAnnotatedWith(Service.class);
                }
            """.trimIndent(),
        )

        assertTrue(rule is ClassConventionRule)
        rule as ClassConventionRule
        assertEquals("domain_should_not_be_service", rule.ruleName)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), rule.predicate)
        assertEquals(ConditionExpr.BeAnnotatedWith("org.springframework.stereotype.Service", required = true), rule.condition)
        assertEquals(RulePolarity.NEGATIVE, rule.polarity)
    }

    fun testParsesAnalyzeClassesScopeAndBecauseReason() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = {"org.example", "com.example"})
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_annotation_must_be_exclusive =
                            classes()
                                    .that()
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper")
                                    .because("Primary and secondary mapper annotations must be exclusive.");
                }
            """.trimIndent(),
        )

        assertTrue(rule is ClassConventionRule)
        assertEquals(AnalyzeScope.Packages(listOf("org.example", "com.example")), rule.analyzeScope)
        assertEquals("Primary and secondary mapper annotations must be exclusive.", rule.reason)
    }

    fun testAnalyzeClassesLiteralConstantAndMixedConstantScopes() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        val cases = mapOf(
            "analyzeScopeLiteral" to listOf("com.allowed"),
            "analyzeScopeConstant" to listOf("com.allowed"),
            "analyzeScopeMixedConstants" to listOf("com.literal", "com.allowed", "com.concatenated"),
        )
        cases.forEach { (fixture, packages) ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNotNull(fixture, discovery.liveRule)
            assertEquals(fixture, AnalyzeScope.Packages(packages), discovery.descriptor.scope)
            packages.forEach {
                assertTrue(discovery.descriptor.scope.includes(it))
                assertTrue(discovery.descriptor.scope.includes("$it.child"))
                assertFalse(discovery.descriptor.scope.includes("${it}Other"))
            }
        }
    }

    fun testAnalyzeClassesBareAndEmptyAttributesUseAnnotatedClassPackage() {
        listOf("analyzeScopeBare", "analyzeScopeEmpty").forEach { fixture ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNotNull(fixture, discovery.liveRule)
            assertEquals(AnalyzeScope.Packages(listOf("com.rules")), discovery.descriptor.scope)
            assertTrue(discovery.descriptor.scope.includes("com.rules.child"))
            assertFalse(discovery.descriptor.scope.includes("com.rulesOther"))
            assertFalse(discovery.descriptor.scope.includes("com.outside"))
        }
    }

    fun testAnalyzeClassesPackagesOfAndPackagesAreCombinedWithoutPartialValues() {
        myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        val packagesOf = discoverSingleRule(testData("archrules/analyzeScopePackagesOf.java"))
        assertNotNull(packagesOf.liveRule)
        assertEquals(AnalyzeScope.Packages(listOf("com.allowed.domain")), packagesOf.descriptor.scope)
        val combined = discoverSingleRule(testData("archrules/analyzeScopeCombinedPackages.java"))
        assertNotNull(combined.liveRule)
        assertEquals(AnalyzeScope.Packages(listOf("com.literal", "com.allowed.domain", "com.rules")), combined.descriptor.scope)
        assertFalse(combined.descriptor.scope.includes("com.allowed"))
    }

    fun testAnalyzeClassesUnknownOrCustomImportScopesRetainOnlyMetadata() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        listOf(
            "analyzeScopeUnknownPackages", "analyzeScopeMissingPackage", "analyzeScopeMutablePackage", "analyzeScopeDynamicPackage", "analyzeScopeUnknownPackagesOf",
            "analyzeScopePrimitivePackagesOf", "analyzeScopeLocations", "analyzeScopeImportOptions",
            "analyzeScopeWholeClasspath", "analyzeScopeUnknownWholeClasspath", "analyzeScopeClasses",
        ).forEach { fixture ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNull(fixture, discovery.liveRule)
            assertEquals(fixture, AnalyzeScope.Unknown, discovery.descriptor.scope)
            // Scope fixtures differ in what makes them unsupported; this test guards scope metadata, not reason values.
            assertTrue(discovery.descriptor.supportStatus is SupportStatus.Unsupported)
            assertEquals("Import scope must be preserved.", discovery.descriptor.reason)
            assertFalse(discovery.descriptor.scope.includes("com.allowed"))
            assertFalse(discovery.descriptor.scope.includes("com.outside"))
        }
    }

    fun testAnalyzeClassesWithBuiltInImportOptionIsSupportedWithTheOptionInItsScope() {
        myFixture.addArchUnitImportOptionDeclaration()
        val discovery = discoverSingleRule(testData("archrules/analyzeScopeBuiltInImportOption.java"))

        assertNotNull(discovery.liveRule)
        assertEquals(SupportStatus.Supported, discovery.descriptor.supportStatus)
        val expected = AnalyzeScope.Packages(listOf("com.allowed"), setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS))
        assertEquals(expected, discovery.descriptor.scope)
        assertEquals(expected, discovery.liveRule?.analyzeScope)
        assertTrue(discovery.descriptor.scope.includes("com.allowed.child"))
        assertFalse(discovery.descriptor.scope.includes("com.outside"))
    }

    /** Every built-in option, written as a nested, imported, or fully qualified class literal, combines with empty packages. */
    fun testAnalyzeClassesWithSeveralBuiltInImportOptionsKeepsEveryOption() {
        myFixture.addArchUnitImportOptionDeclaration()
        val discovery = discoverSingleRule(testData("archrules/analyzeScopeBuiltInImportOptions.java"))

        assertNotNull(discovery.liveRule)
        assertEquals(AnalyzeScope.Packages(listOf("com.rules"), BuiltInImportOption.entries.toSet()), discovery.descriptor.scope)
    }

    fun testAnalyzeClassesWithUserDefinedOrUnresolvedImportOptionRetainsOnlyMetadata() {
        myFixture.addArchUnitImportOptionDeclaration()
        listOf("analyzeScopeUserImportOption", "analyzeScopeUnresolvedImportOption").forEach { fixture ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNull(fixture, discovery.liveRule)
            assertEquals(fixture, AnalyzeScope.Unknown, discovery.descriptor.scope)
            assertTrue(fixture, discovery.descriptor.supportStatus is SupportStatus.Unsupported)
        }
    }

    fun testAnalyzeClassesUnnamedPackageAndEmptyPackageImportRoot() {
        listOf("analyzeScopeDefaultPackage", "analyzeScopeEmptyPackage").forEach { fixture ->
            val discovery = discoverSingleRule(testData("archrules/$fixture.java"))
            assertNotNull(discovery.liveRule)
            assertEquals(AnalyzeScope.Packages(listOf("")), discovery.descriptor.scope)
            assertTrue(discovery.descriptor.scope.includes(""))
            assertTrue(discovery.descriptor.scope.includes("com.example"))
        }
    }

    fun testParsesAnnotationExclusivityRuleWithStringArguments() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_annotation_must_be_exclusive =
                            classes()
                                    .that()
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper");
                }
            """.trimIndent(),
        )

        rule as ClassConventionRule
        assertEquals("mapper_annotation_must_be_exclusive", rule.ruleName)
        assertEquals(PredicateExpr.AreAnnotatedWith("org.apache.ibatis.annotations.Mapper"), rule.predicate)
        assertEquals(ConditionExpr.BeAnnotatedWith("org.example.SecondaryMapper", required = false), rule.condition)
        assertEquals(RulePolarity.POSITIVE, rule.polarity)
    }

    /** An undotted String can name only an annotation in the default package, which is not resolved from a String. */
    fun testUndottedAnnotationStringLeavesTheExclusivityShapeUnresolved() {
        val dotted = discoverSingleRule(classConventionRule("areAnnotatedWith(\"com.example.Mapper\")", "notBeAnnotatedWith(\"com.example.Secondary\")"))
        assertTrue(dotted.liveRule is ClassConventionRule)

        val undotted = discoverSingleRule(classConventionRule("areAnnotatedWith(\"com.example.Mapper\")", "notBeAnnotatedWith(\"Secondary\")"))
        assertNull(undotted.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("notBeAnnotatedWith", "Secondary"), undotted.unsupportedReason())

        val undottedSelector = discoverSingleRule(classConventionRule("areAnnotatedWith(\"Mapper\")", "notBeAnnotatedWith(\"com.example.Secondary\")"))
        assertEquals(null to UnsupportedReason.UnresolvedSymbol("areAnnotatedWith", "Mapper"), undottedSelector.liveRule to undottedSelector.unsupportedReason())
    }

    fun testUndottedAssignableStringLeavesTheInterfaceNamingShapeUnresolved() {
        myFixture.addFileToProject("Target.java", "public interface Target {}")
        val literal = parseSingleRule(
            classConventionRule("haveSimpleNameEndingWith(\"Port\")", "beInterfaces().andShould().beAssignableTo(Target.class)"),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.And(ConditionExpr.BeInterfaces(required = true), ConditionExpr.BeAssignableTo("Target", required = true)),
            literal.condition,
        )

        val undotted = discoverSingleRule(
            classConventionRule("haveSimpleNameEndingWith(\"Port\")", "beInterfaces().andShould().beAssignableTo(\"Target\")"),
        )
        assertNull(undotted.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("beAssignableTo", "Target"), undotted.unsupportedReason())
    }

    fun testUndottedMetaAnnotationStringLeavesTheMethodMetaShapeUnresolved() {
        myFixture.addFileToProject("com/example/Proxy.java", "package com.example; public @interface Proxy {}")
        val selector = "methods().that().areDeclaredInClassesThat().areInterfaces()"
        val dotted = discoverSingleRule(exactRule("$selector.should().notBeMetaAnnotatedWith(\"com.example.Proxy\")", "methods"))
        assertTrue(dotted.liveRule is MemberConventionRule)

        val undotted = discoverSingleRule(exactRule("$selector.should().notBeMetaAnnotatedWith(\"Proxy\")", "methods"))
        assertNull(undotted.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "Proxy"), undotted.unsupportedReason())
    }

    fun testDiscoversSupportedRuleDescriptorWithoutChangingLiveRuleParse() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = "com.example")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controller_classes_should_end_with_controller =
                            classes()
                                    .that()
                                    .resideInAPackage("..controller..")
                                    .should()
                                    .haveSimpleNameEndingWith("Controller")
                                    .because("Controllers stay visible at the edge.");
                }
            """.trimIndent(),
        )

        val discovered = ArchRuleParser.discover(source) ?: error("Expected discovered rule metadata")

        assertEquals("controller_classes_should_end_with_controller", discovered.ruleName)
        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(discovered.liveRule, ArchRuleParser.discover(source)?.liveRule)
        assertEquals(SubjectKind.Classes, discovered.descriptor.subject)
        assertEquals(source.fieldPointer, discovered.descriptor.sourcePointer)
        assertEquals(AnalyzeScope.Packages(listOf("com.example")), discovered.descriptor.scope)
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertEquals("Controllers stay visible at the edge.", discovered.descriptor.reason)
    }

    fun testDiscoversDescriptorsForExistingSupportedRuleFamilies() {
        val packageDependencyBan = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )
        assertNotNull(packageDependencyBan.liveRule.asDependencyRule)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), packageDependencyBan.descriptor.predicate)
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            packageDependencyBan.descriptor.condition,
        )
        assertEquals(RulePolarity.NEGATIVE, packageDependencyBan.descriptor.polarity)
        assertEquals(SupportStatus.Supported, packageDependencyBan.descriptor.supportStatus)

        val classNameSuffix = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controller_classes_should_end_with_controller =
                            classes()
                                    .that()
                                    .resideInAPackage("..controller..")
                                    .should()
                                    .haveSimpleNameEndingWith("Controller");
                }
            """.trimIndent(),
        )
        assertTrue(classNameSuffix.liveRule is ClassConventionRule)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..controller..")), classNameSuffix.descriptor.predicate)
        assertEquals(ConditionExpr.HaveSimpleNameEndingWith("Controller", required = true), classNameSuffix.descriptor.condition)
        assertEquals(SupportStatus.Supported, classNameSuffix.descriptor.supportStatus)

        val forbiddenAnnotation = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import org.springframework.stereotype.Service;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_be_service =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .beAnnotatedWith(Service.class);
                }
            """.trimIndent(),
        )
        assertTrue(forbiddenAnnotation.liveRule is ClassConventionRule)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), forbiddenAnnotation.descriptor.predicate)
        assertEquals(
            ConditionExpr.BeAnnotatedWith("org.springframework.stereotype.Service", required = true),
            forbiddenAnnotation.descriptor.condition,
        )
        assertEquals(RulePolarity.NEGATIVE, forbiddenAnnotation.descriptor.polarity)
        assertEquals(SupportStatus.Supported, forbiddenAnnotation.descriptor.supportStatus)

        val annotationExclusivity = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_annotation_must_be_exclusive =
                            classes()
                                    .that()
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper");
                }
            """.trimIndent(),
        )
        assertTrue(annotationExclusivity.liveRule is ClassConventionRule)
        assertEquals(
            PredicateExpr.AreAnnotatedWith("org.apache.ibatis.annotations.Mapper"),
            annotationExclusivity.descriptor.predicate,
        )
        assertEquals(
            ConditionExpr.BeAnnotatedWith("org.example.SecondaryMapper", required = false),
            annotationExclusivity.descriptor.condition,
        )
        assertEquals(SupportStatus.Supported, annotationExclusivity.descriptor.supportStatus)
    }

    fun testDiscoversSupportedDescriptorForResideInAnyPackageDependencyRuleWithAnyPackageOnSourceAndTarget() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule application_should_not_depend_on_adapters =
                            noClasses()
                                    .that()
                                    .resideInAnyPackage("..application..", "..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAnyPackage("..adapter..", "..infrastructure..");
                }
            """.trimIndent(),
        )

        assertNotNull(discovered.liveRule.asDependencyRule)
        assertEquals(listOf("..application..", "..domain.."), discovered.liveRule.selectorPackagePatterns)
        assertEquals(listOf("..adapter..", "..infrastructure.."), discovered.liveRule.dependencyTargetPackagePatterns)
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertEquals(
            PredicateExpr.ResideInPackages(listOf("..application..", "..domain..")),
            discovered.descriptor.predicate,
        )
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..adapter..", "..infrastructure.."))),
            discovered.descriptor.condition,
        )
    }

    fun testDiscoversSupportedDescriptorForResideInAnyPackageDependencyRule() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAnyPackage("..infrastructure..", "..adapter..");
                }
            """.trimIndent(),
        )

        assertNotNull(discovered.liveRule.asDependencyRule)
        assertEquals("domain_should_not_depend_on_infrastructure", discovered.ruleName)
        assertEquals(listOf("..domain.."), discovered.liveRule.selectorPackagePatterns)
        assertEquals(listOf("..infrastructure..", "..adapter.."), discovered.liveRule.dependencyTargetPackagePatterns)
        assertEquals(SubjectKind.Classes, discovered.descriptor.subject)
        assertEquals(AnalyzeScope.All, discovered.descriptor.scope)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), discovered.descriptor.predicate)
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure..", "..adapter.."))),
            discovered.descriptor.condition,
        )
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testDiscoversLeftAssociativeBooleanPredicateDescriptor() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule boolean_predicate_rule =
                            classes()
                                    .that()
                                    .haveSimpleNameEndingWith("Adapter")
                                    .and()
                                    .areInterfaces()
                                    .or()
                                    .areAnnotatedWith("com.example.Marker")
                                    .should()
                                    .beInterfaces();
                }
            """.trimIndent(),
        )

        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(
            PredicateExpr.Or(
                PredicateExpr.And(
                    PredicateExpr.HaveSimpleNameEndingWith("Adapter"),
                    PredicateExpr.AreInterfaces(expected = true),
                ),
                PredicateExpr.AreAnnotatedWith("com.example.Marker"),
            ),
            discovered.descriptor.predicate,
        )
        assertEquals(ConditionExpr.BeInterfaces(required = true), discovered.descriptor.condition)
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testBooleanPredicateDoesNotPartiallyMatchLiveAnnotationRule() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_or_adapter_should_not_be_secondary =
                            classes()
                                    .that()
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .or()
                                    .haveSimpleNameEndingWith("Adapter")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper");
                }
            """.trimIndent(),
        )

        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(
            PredicateExpr.Or(
                PredicateExpr.AreAnnotatedWith("org.apache.ibatis.annotations.Mapper"),
                PredicateExpr.HaveSimpleNameEndingWith("Adapter"),
            ),
            discovered.descriptor.predicate,
        )
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testConsecutiveClassPredicatesStayMetadataOnly() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_in_persistence_should_not_be_secondary =
                            classes()
                                    .that()
                                    .resideInAPackage("..persistence..")
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper");
                }
            """.trimIndent(),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnsupportedCall("areAnnotatedWith", 3, UnsupportedCallKind.UNSUPPORTED_COMBINATION), discovered.unsupportedReason())
    }

    fun testClassPredicatesRequireExplicitThatSelector() {
        val allClasses = discoverSingleRule(exactRule("classes().should().beEnums()", "classes"))
        assertTrue(allClasses.liveRule is ClassConventionRule)
        assertEquals(PredicateExpr.All, allClasses.descriptor.predicate)

        val explicitSelector = discoverSingleRule(classConventionRule("areNotEnums()", "beEnums()"))
        assertTrue(explicitSelector.liveRule is ClassConventionRule)

        val selectorless = discoverSingleRule(
            exactRule("classes().areNotEnums().should().beEnums()", "classes"),
        )
        assertNull(selectorless.liveRule)
        assertEquals(UnsupportedReason.UnsupportedCall("areNotEnums", 1, UnsupportedCallKind.UNSUPPORTED_AT_POSITION), selectorless.unsupportedReason())
    }

    fun testParsesQueryMapperInterfaceNamingSubset() {
        val discovered = discoverSingleRule(
            """
                package com.example.rules;

                import com.example.QueryMapper;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule query_mappers_should_be_interfaces =
                            classes()
                                    .that()
                                    .haveSimpleNameEndingWith("QueryMapper")
                                    .should()
                                    .beInterfaces()
                                    .andShould()
                                    .beAssignableTo(QueryMapper.class);
                }
            """.trimIndent(),
        )

        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(PredicateExpr.HaveSimpleNameEndingWith("QueryMapper"), discovered.descriptor.predicate)
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.BeInterfaces(required = true),
                ConditionExpr.BeAssignableTo("com.example.QueryMapper", required = true),
            ),
            discovered.descriptor.condition,
        )
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testParsesLiteralClassAndMethodMetaAnnotationSubsets() {
        myFixture.addFileToProject("com/example/Proxy.java", "package com.example; public @interface Proxy {}")
        val classRule = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule interface_proxy_annotations_are_forbidden =
                            classes()
                                    .that()
                                    .areInterfaces()
                                    .should()
                                    .notBeMetaAnnotatedWith("com.example.Proxy");
                }
            """.trimIndent(),
        )
        assertTrue(classRule.liveRule is ClassConventionRule)
        assertEquals(SubjectKind.Classes, classRule.descriptor.subject)
        assertEquals(PredicateExpr.AreInterfaces(expected = true), classRule.descriptor.predicate)
        assertEquals(
            ConditionExpr.BeMetaAnnotatedWith("com.example.Proxy", required = false),
            classRule.descriptor.condition,
        )

        val methodRule = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule interface_method_proxy_annotations_are_forbidden =
                            methods()
                                    .that()
                                    .areDeclaredInClassesThat()
                                    .areInterfaces()
                                    .should()
                                    .notBeMetaAnnotatedWith("com.example.Proxy");
                }
            """.trimIndent(),
        )
        assertEquals(
            MemberConditionExpr.BeAnnotatedWith("com.example.Proxy", metaAnnotated = true, required = false),
            (methodRule.liveRule as MemberConventionRule).condition,
        )
        assertEquals(SubjectKind.Methods, methodRule.descriptor.subject)
        assertEquals(
            PredicateExpr.Leaf("areDeclaredInClassesThat(areInterfaces)"),
            methodRule.descriptor.predicate,
        )
        assertEquals(
            ConditionExpr.Leaf("notBeMetaAnnotatedWith(com.example.Proxy)"),
            methodRule.descriptor.condition,
        )
    }

    fun testUnevaluatedRuleShowsADeclaringClassSelectorInTheNotationOfALiveRule() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule interface_methods = methods().that().areDeclaredInClassesThat().areInterfaces().should().haveNameStartingWith("get");
                }
            """.trimIndent(),
        )
        assertNull(discovered.liveRule)
        assertEquals(PredicateExpr.Leaf("areDeclaredInClassesThat(areInterfaces)"), discovered.descriptor.predicate)
    }

    fun testPositiveNotBeMetaAnnotatedWithIsLiveForEveryMemberSubject() {
        myFixture.addFileToProject("com/example/Proxy.java", "package com.example; public @interface Proxy {}")
        val selectors = listOf(
            "methods()",
            "methods().that().areDeclaredInClassesThat().resideInAPackage(\"..service..\")",
            "methods().that().areMetaAnnotatedWith(com.example.Proxy.class)",
        )
        selectors.forEach { selector ->
            val rule = parseSingleRule(exactRule("$selector.should().notBeMetaAnnotatedWith(com.example.Proxy.class)", "methods"))
            assertEquals(
                selector,
                MemberConditionExpr.BeAnnotatedWith("com.example.Proxy", metaAnnotated = true, required = false),
                (rule as MemberConventionRule).condition,
            )
            assertEquals(selector, RulePolarity.POSITIVE, rule.polarity)
        }

        listOf("members", "fields", "codeUnits", "constructors").forEach { entryPoint ->
            val rule = parseSingleRule(exactRule("$entryPoint().should().notBeMetaAnnotatedWith(com.example.Proxy.class)", entryPoint))
            assertEquals(
                entryPoint,
                MemberConditionExpr.BeAnnotatedWith("com.example.Proxy", metaAnnotated = true, required = false),
                (rule as MemberConventionRule).condition,
            )
        }
    }

    fun testCustomPredicateHelperIsUnsupportedForFirstSlice() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule proxy_annotation_rule =
                            classes()
                                    .that()
                                    .areInterfaces()
                                    .should()
                                    .notBeMetaAnnotatedWith(proxyAnnotations());
                }
            """.trimIndent(),
        )

        assertNull(ArchRuleParser.discover(source)?.liveRule)
        val discovered = ArchRuleParser.discover(source) ?: error("Expected unsupported rule metadata")
        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnsupportedArgument("notBeMetaAnnotatedWith", 0, "helper call"), discovered.unsupportedReason())
    }

    fun testHelperBackedCustomConditionsHaveStableMetadataAcrossSubjects() {
        val file = configureJava(testData("archrules/helperBackedCustomConditions.java"))
        val discoveries = ArchRuleSourceFinder.findInFile(file)
            .mapNotNull(ArchRuleParser::discover)
            .associateBy { it.ruleName }
        val expected = mapOf(
            "class_helper_condition" to Triple(SubjectKind.Classes, "customClassCondition()", "class invariant"),
            "method_helper_condition" to Triple(SubjectKind.Methods, "customMethodCondition()", "method invariant"),
            "constructor_helper_condition" to
                Triple(SubjectKind.Constructors, "customConstructorCondition()", "constructor invariant"),
            "field_helper_condition" to Triple(SubjectKind.Fields, "customFieldCondition()", "field invariant"),
        )

        assertEquals(expected.keys, discoveries.keys)
        expected.forEach { (ruleName, metadata) ->
            val discovered = discoveries.getValue(ruleName)
            assertNull(discovered.liveRule)
            assertEquals(metadata.first, discovered.descriptor.subject)
            assertEquals(ConditionExpr.Leaf(metadata.second), discovered.descriptor.condition)
            assertEquals(metadata.third, discovered.descriptor.reason)
            assertEquals(
                SupportStatus.Unsupported(UnsupportedReason.HelperBackedCustomCondition),
                discovered.descriptor.supportStatus,
            )
        }
    }

    fun testNoClassesIsLiveOnlyWithASingleBeAnnotatedWithCondition() {
        listOf(
            "noClasses().should().beAnnotatedWith(com.example.Service.class)",
            "noClasses().that().areNotEnums().should().beAnnotatedWith(com.example.Service.class)",
            "noClasses().that().areAnnotatedWith(org.springframework.stereotype.Service.class).should().beAnnotatedWith(\"com.example.Service\")",
        ).forEach { chain ->
            val rule = parseSingleRule(exactRule(chain, "noClasses")) as ClassConventionRule
            assertEquals(chain, ConditionExpr.BeAnnotatedWith("com.example.Service", required = true), rule.condition)
            assertEquals(chain, RulePolarity.NEGATIVE, rule.polarity)
        }

        // The blocking call is the first condition call that a negative class rule does not take, at its own index.
        listOf(
            "beAssignableTo(com.example.QueryMapper.class)" to ("beAssignableTo" to UnsupportedCallKind.UNSUPPORTED_POLARITY),
            "resideInAPackage(\"..domain..\")" to ("resideInAPackage" to UnsupportedCallKind.UNSUPPORTED_POLARITY),
            "haveSimpleNameEndingWith(\"Service\")" to ("haveSimpleNameEndingWith" to UnsupportedCallKind.UNSUPPORTED_POLARITY),
            "beInterfaces()" to ("beInterfaces" to UnsupportedCallKind.UNSUPPORTED_POLARITY),
            "implement(com.example.QueryMapper.class)" to ("implement" to UnsupportedCallKind.UNSUPPORTED_POLARITY),
            "notBeAnnotatedWith(com.example.Service.class)" to ("notBeAnnotatedWith" to UnsupportedCallKind.UNSUPPORTED_POLARITY),
            "beMetaAnnotatedWith(com.example.Service.class)" to ("beMetaAnnotatedWith" to UnsupportedCallKind.UNSUPPORTED_POLARITY),
            "beAnnotatedWith(com.example.Service.class).andShould().beInterfaces()" to
                ("andShould" to UnsupportedCallKind.UNSUPPORTED_COMBINATION),
            "beAnnotatedWith(com.example.Service.class).orShould().beAnnotatedWith(org.springframework.stereotype.Service.class)" to
                ("orShould" to UnsupportedCallKind.UNSUPPORTED_COMBINATION),
        ).forEach { (condition, cause) ->
            listOf("noClasses()" to 2, "noClasses().that().areNotEnums()" to 4).forEach { (selector, conditionIndex) ->
                val chain = "$selector.should().$condition"
                val discovery = discoverSingleRule(exactRule(chain, "noClasses"))
                val (name, kind) = cause
                val index = if (name == "andShould" || name == "orShould") conditionIndex + 1 else conditionIndex
                assertNull(chain, discovery.liveRule)
                assertEquals(chain, UnsupportedReason.UnsupportedCall(name, index, kind), discovery.unsupportedReason())
            }
        }
    }

    fun testUnqualifiedForbiddenAnnotationWithoutImportIsUnsupported() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_be_service =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .beAnnotatedWith(Service.class);
                }
            """.trimIndent(),
        )

        assertNull(ArchRuleParser.discover(source)?.liveRule)
    }

    fun testMethodStyleArchTestIsListedAsMetadataOnlyWhenTheAnnotationResolvesToArchUnit() {
        val file = configureJava(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.core.domain.JavaClasses;

                class ArchitectureRules {
                    @ArchTest
                    void domain_rule(JavaClasses classes) {
                    }
                }
            """.trimIndent(),
        )

        assertTrue(ArchRuleSourceFinder.findInFile(file).isEmpty())

        addArchTestAnnotation()
        val source = ArchRuleSourceFinder.findInFile(file).single() as UnsupportedArchTestSource
        assertEquals(UnsupportedDeclarationShape.ARCH_TEST_METHOD, source.shape)
        val discovered = ArchRuleParser.discover(source) ?: error("Expected metadata for the method")
        assertNull(discovered.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedDeclaration(UnsupportedDeclarationShape.ARCH_TEST_METHOD)),
            discovered.descriptor.supportStatus,
        )
    }

    fun testAmbiguousSimpleArchTestAndArchRuleWithoutImportsAreIgnored() {
        val file = configureJava(
            """
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule ambiguous = noClasses();
                }
            """.trimIndent(),
        )

        assertTrue(ArchRuleSourceFinder.findInFile(file).isEmpty())
    }

    fun testNonStaticOrNonFinalArchRuleFieldsAreMetadataOnlyWhenTheAnnotationResolvesToArchUnit() {
        val file = configureJava(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    final ArchRule non_static_rule =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

                    @ArchTest
                    static ArchRule non_final_rule =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )

        assertTrue(ArchRuleSourceFinder.findInFile(file).isEmpty())

        addArchTestAnnotation()
        val discoveries = ArchRuleSourceFinder.findInFile(file).mapNotNull(ArchRuleParser::discover)
        assertEquals(
            mapOf(
                "non_static_rule" to UnsupportedDeclarationShape.NOT_STATIC,
                "non_final_rule" to UnsupportedDeclarationShape.NOT_FINAL,
            ),
            discoveries.associate { discovery ->
                assertNull(discovery.liveRule)
                val reason = (discovery.descriptor.supportStatus as SupportStatus.Unsupported).reason
                discovery.ruleName to (reason as UnsupportedReason.UnsupportedDeclaration).shape
            },
        )
    }

    private fun addArchTestAnnotation() {
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
    }

    fun testSupportsClassConventionWithResideInAnyPackage() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule services_should_have_suffix =
                            classes()
                                    .that()
                                    .resideInAnyPackage("..service..", "..application..")
                                    .should()
                                    .haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )

        val discovered = ArchRuleParser.discover(source) ?: error("Expected supported rule")
        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(
            PredicateExpr.ResideInPackages(listOf("..service..", "..application..")),
            discovered.descriptor.predicate,
        )
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testMalformedRuleDoesNotParse() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule malformed = noClasses();
                }
            """.trimIndent(),
        )

        assertNull(ArchRuleParser.discover(source)?.liveRule)
    }

    fun testParsesEveryStaticClassPredicateLeaf() {
        val cases = listOf(
            "areAnnotatedWith(\"com.example.Required\")" to PredicateExpr.AreAnnotatedWith("com.example.Required"),
            "areNotAnnotatedWith(\"com.example.Forbidden\")" to PredicateExpr.AreNotAnnotatedWith("com.example.Forbidden"),
            "resideInAPackage(\"..service..\")" to PredicateExpr.ResideInPackages(listOf("..service..")),
            "resideInAnyPackage(\"..service..\", \"..api..\")" to
                PredicateExpr.ResideInPackages(listOf("..service..", "..api..")),
            "haveSimpleNameEndingWith(\"Service\")" to PredicateExpr.HaveSimpleNameEndingWith("Service"),
            "haveSimpleNameNotEndingWith(\"Impl\")" to PredicateExpr.HaveSimpleNameNotEndingWith("Impl"),
            "areInterfaces()" to PredicateExpr.AreInterfaces(expected = true),
            "areNotInterfaces()" to PredicateExpr.AreInterfaces(expected = false),
            "areEnums()" to PredicateExpr.AreEnums(expected = true),
            "areNotEnums()" to PredicateExpr.AreEnums(expected = false),
        )

        cases.forEach { (predicate, expected) ->
            val discovered = discoverSingleRule(classConventionRule(predicate, "beEnums()"))
            assertTrue("$predicate should be supported", discovered.liveRule is ClassConventionRule)
            assertEquals(expected, discovered.descriptor.predicate)
        }
    }

    fun testClassPackagePatternsFollowArchUnitPackageIdentifierValidation() {
        listOf(
            "com.example.service",
            "..service..",
            "..service",
            "com.example..",
            "..service.*",
            "com.example.(*)..",
            "..[api|web]..",
            "com..service",
            "com.*.service",
        ).forEach { pattern ->
            val discovered = discoverSingleRule(
                classConventionRule("resideInAPackage(\"$pattern\")", "beEnums()"),
            )
            assertTrue("$pattern should be supported", discovered.liveRule is ClassConventionRule)
        }

        val invalidRules = listOf(
            classConventionRule("resideInAPackage(\"com...service\")", "beEnums()") to
                invalidPackageIdentifier("resideInAPackage", 0, "com...service"),
            classConventionRule("resideInAnyPackage(\"..service..\", \"com.**.service\")", "beEnums()") to
                invalidPackageIdentifier("resideInAnyPackage", 1, "com.**.service"),
            classConventionRule("areNotEnums()", "resideInAPackage(\"com.(..)\")") to
                invalidPackageIdentifier("resideInAPackage", 0, "com.(..)"),
            classConventionRule("areNotEnums()", "resideInAnyPackage(\"..service..\", \"com.[service]\")") to
                invalidPackageIdentifier("resideInAnyPackage", 1, "com.[service]"),
        )
        invalidRules.forEach { (code, reason) ->
            val discovered = discoverSingleRule(code)
            assertNull(discovered.liveRule)
            assertEquals(SupportStatus.Unsupported(reason), discovered.descriptor.supportStatus)
        }
    }

    fun testExactHandlersKeepInvalidPackageIdentifiersMetadataOnly() {
        val cases = listOf(
            Triple(
                "dependency source mixed list",
                exactRule(
                    "noClasses().that().resideInAnyPackage(\"..domain..\", \"com...service\").should()" +
                        ".dependOnClassesThat().resideInAPackage(\"..infrastructure..\")",
                    "noClasses",
                ),
                invalidPackageIdentifier("resideInAnyPackage", 1, "com...service"),
            ),
            Triple(
                "dependency target mixed list",
                exactRule(
                    "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
                        ".resideInAnyPackage(\"..infrastructure..\", \"com.**.adapter\")",
                    "noClasses",
                ),
                invalidPackageIdentifier("resideInAnyPackage", 1, "com.**.adapter"),
            ),
            Triple(
                "suffix double-dot capture",
                exactRule(
                    "classes().that().resideInAPackage(\"com.(..).service\").should().haveSimpleNameEndingWith(\"Service\")",
                    "classes",
                ),
                invalidPackageIdentifier("resideInAPackage", 0, "com.(..).service"),
            ),
            Triple(
                "suffix brackets without alternative",
                exactRule(
                    "classes().that().resideInAPackage(\"com.[service]\").should().haveSimpleNameEndingWith(\"Service\")",
                    "classes",
                ),
                invalidPackageIdentifier("resideInAPackage", 0, "com.[service]"),
            ),
            Triple(
                "forbidden annotation triple dot",
                exactRule(
                    "noClasses().that().resideInAPackage(\"com...domain\").should()" +
                        ".beAnnotatedWith(com.example.Service.class)",
                    "noClasses",
                ),
                invalidPackageIdentifier("resideInAPackage", 0, "com...domain"),
            ),
            Triple(
                "forbidden annotation top-level alternation",
                exactRule(
                    "noClasses().that().resideInAPackage(\"com.domain|service\").should()" +
                        ".beAnnotatedWith(com.example.Service.class)",
                    "noClasses",
                ),
                invalidPackageIdentifier("resideInAPackage", 0, "com.domain|service"),
            ),
        )

        cases.forEach { (name, code, reason) ->
            val discovered = discoverSingleRule(code)
            assertNull("$name must stay metadata-only", discovered.liveRule)
            assertEquals(name, SupportStatus.Unsupported(reason), discovered.descriptor.supportStatus)
        }
    }

    fun testInvalidPackageIdentifiersExplainMemberAndPackageArrayRules() {
        val memberRule = discoverSingleRule(
            exactRule(
                "methods().that().areDeclaredInClassesThat().resideInAPackage(\"com...util\").should().beStatic()",
                "methods",
            ),
        )
        val packageArrayRule = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                class ArchitectureRules {
                    private static final String[] PACKAGES = {"..util..", "com.**.util"};
                    @ArchTest static final ArchRule rule = classes().that().resideInAnyPackage(PACKAGES).should().beRecords();
                }
            """.trimIndent(),
        )

        assertNull(memberRule.liveRule)
        assertEquals(
            SupportStatus.Unsupported(invalidPackageIdentifier("resideInAPackage", 0, "com...util")),
            memberRule.descriptor.supportStatus,
        )
        assertNull(packageArrayRule.liveRule)
        assertEquals(
            SupportStatus.Unsupported(invalidPackageIdentifier("resideInAnyPackage", 0, "com.**.util")),
            packageArrayRule.descriptor.supportStatus,
        )
    }

    fun testResolvedPackageArrayAcceptsArchUnitPackagePatterns() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                class ArchitectureRules {
                    private static final String[] PACKAGES = {"..util..", "..service.*"};
                    @ArchTest static final ArchRule rule = classes().that().resideInAnyPackage(PACKAGES).should().beInterfaces();
                }
            """.trimIndent(),
        )

        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..util..", "..service.*")), discovered.descriptor.predicate)
    }

    fun testExactHandlersKeepSupportedPackagePatternFormsLive() {
        val packageDependency = discoverSingleRule(
            exactRule(
                "noClasses().that().resideInAPackage(\"com.example.domain\").should()" +
                    ".dependOnClassesThat().resideInAPackage(\"org.example.infrastructure..\")",
                "noClasses",
            ),
        )
        val suffix = discoverSingleRule(
            exactRule(
                "classes().that().resideInAPackage(\"..controller\").should().haveSimpleNameEndingWith(\"Controller\")",
                "classes",
            ),
        )
        val forbiddenAnnotation = discoverSingleRule(
            exactRule(
                "noClasses().that().resideInAPackage(\"com.example.domain..\").should()" +
                    ".beAnnotatedWith(com.example.Service.class)",
                "noClasses",
            ),
        )

        assertNotNull(packageDependency.liveRule.asDependencyRule)
        assertTrue(suffix.liveRule is ClassConventionRule)
        assertTrue(forbiddenAnnotation.liveRule is ClassConventionRule)
    }

    fun testArchUnitPackagePatternsMakeDependencySuffixAndConventionRulesLive() {
        listOf("..service.*", "com.example.(*)..", "..[api|web]..").forEach { pattern ->
            val cases = listOf(
                LivePackagePatternCase(
                    "dependency source",
                    exactRule(
                        "noClasses().that().resideInAPackage(\"$pattern\").should()" +
                            ".dependOnClassesThat().resideInAPackage(\"..infrastructure..\")",
                        "noClasses",
                    ),
                ) { it.asDependencyRule.selectorPackagePatterns },
                LivePackagePatternCase(
                    "dependency target",
                    exactRule(
                        "noClasses().that().resideInAPackage(\"..domain..\").should()" +
                            ".dependOnClassesThat().resideInAnyPackage(\"..infrastructure..\", \"$pattern\")",
                        "noClasses",
                    ),
                ) { it.dependencyTargetPackagePatterns },
                LivePackagePatternCase(
                    "class suffix",
                    exactRule(
                        "classes().that().resideInAPackage(\"$pattern\").should().haveSimpleNameEndingWith(\"Service\")",
                        "classes",
                    ),
                ) { it.selectorPackagePatterns },
                LivePackagePatternCase(
                    "forbidden annotation",
                    exactRule(
                        "noClasses().that().resideInAPackage(\"$pattern\").should()" +
                            ".beAnnotatedWith(com.example.Service.class)",
                        "noClasses",
                    ),
                ) { it.selectorPackagePatterns },
                LivePackagePatternCase(
                    "class convention predicate",
                    classConventionRule("resideInAnyPackage(\"..util..\", \"$pattern\")", "beInterfaces()"),
                ) { ((it as? ClassConventionRule)?.predicate as? PredicateExpr.ResideInPackages)?.patterns },
                LivePackagePatternCase(
                    "class convention condition",
                    classConventionRule("areInterfaces()", "resideInAPackage(\"$pattern\")"),
                ) { ((it as? ClassConventionRule)?.condition as? ConditionExpr.ResideInPackages)?.patterns },
                LivePackagePatternCase(
                    "member declaring class",
                    exactRule(
                        "methods().that().areDeclaredInClassesThat().resideInAPackage(\"$pattern\").should().beStatic()",
                        "methods",
                    ),
                ) { rule ->
                    val declaredIn = (rule as? MemberConventionRule)?.predicate as? MemberPredicateExpr.DeclaredInClasses
                    (declaredIn?.predicate as? PredicateExpr.ResideInPackages)?.patterns
                },
            )

            cases.forEach { case ->
                val discovered = discoverSingleRule(case.code)
                assertEquals("$pattern in ${case.shape}", SupportStatus.Supported, discovered.descriptor.supportStatus)
                assertTrue("$pattern in ${case.shape}", case.retainedPatterns(discovered.liveRule)?.contains(pattern) == true)
            }
        }
    }

    fun testClassLiteralsOfDefaultPackageAnnotationsKeepClassConventionsLive() {
        listOf("DefaultMarker", "DefaultTransient").forEach { name ->
            myFixture.addFileToProject("$name.java", "public @interface $name {}")
        }

        val annotationRule = parseSingleRule(
            classConventionRule("areAnnotatedWith(DefaultMarker.class)", "beAnnotatedWith(DefaultTransient.class)"),
        ) as ClassConventionRule
        assertEquals(PredicateExpr.AreAnnotatedWith("DefaultMarker"), annotationRule.predicate)
        assertEquals(ConditionExpr.BeAnnotatedWith("DefaultTransient", required = true), annotationRule.condition)
        val metaAnnotationRule = parseSingleRule(
            classConventionRule("areNotInterfaces()", "notBeMetaAnnotatedWith(DefaultMarker.class)"),
        ) as ClassConventionRule
        assertEquals(ConditionExpr.BeMetaAnnotatedWith("DefaultMarker", required = false), metaAnnotationRule.condition)

        val unresolved = discoverSingleRule(classConventionRule("areInterfaces()", "notBeAnnotatedWith(MissingMarker.class)"))
        assertNull(unresolved.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("notBeAnnotatedWith", "MissingMarker"), unresolved.unsupportedReason())
    }

    fun testDanglingClassPredicateTokensStayMetadataOnly() {
        val malformedRules = mapOf(
            "classes().that().should().beEnums()" to UnsupportedReason.UnsupportedCall("that", 1, UnsupportedCallKind.INCOMPLETE_CHAIN),
            "classes().that().resideInAPackage(\"..service..\").and().should().beEnums()" to
                UnsupportedReason.UnsupportedCall("and", 3, UnsupportedCallKind.INCOMPLETE_CHAIN),
            "classes().that().resideInAPackage(\"..service..\").or().should().beEnums()" to
                UnsupportedReason.UnsupportedCall("or", 3, UnsupportedCallKind.INCOMPLETE_CHAIN),
        )

        malformedRules.forEach { (initializer, reason) ->
            val discovered = discoverSingleRule(exactRule(initializer, "classes"))
            assertNull(discovered.liveRule)
            assertEquals(initializer, reason, discovered.unsupportedReason())
        }
    }

    fun testParsesEveryStaticClassConditionLeafAndLeftAssociativeAndShould() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Base.java",
            "package com.example; public class Base {}",
        )
        val cases = listOf(
            "beAnnotatedWith(\"com.example.Required\")" to ConditionExpr.BeAnnotatedWith("com.example.Required", true),
            "notBeAnnotatedWith(\"com.example.Forbidden\")" to ConditionExpr.BeAnnotatedWith("com.example.Forbidden", false),
            "resideInAPackage(\"..service..\")" to ConditionExpr.ResideInPackages(listOf("..service..")),
            "resideInAnyPackage(\"..service..\", \"..api..\")" to
                ConditionExpr.ResideInPackages(listOf("..service..", "..api..")),
            "haveSimpleNameEndingWith(\"Service\")" to ConditionExpr.HaveSimpleNameEndingWith("Service", true),
            "haveSimpleNameNotEndingWith(\"Impl\")" to ConditionExpr.HaveSimpleNameEndingWith("Impl", false),
            "beInterfaces()" to ConditionExpr.BeInterfaces(required = true),
            "notBeInterfaces()" to ConditionExpr.BeInterfaces(required = false),
            "beEnums()" to ConditionExpr.BeEnums(required = true),
            "notBeEnums()" to ConditionExpr.BeEnums(required = false),
            "beAssignableTo(\"com.example.Base\")" to ConditionExpr.BeAssignableTo("com.example.Base", required = true),
        )

        cases.forEach { (condition, expected) ->
            val discovered = discoverSingleRule(classConventionRule("areEnums()", condition))
            assertTrue("$condition should be supported", discovered.liveRule is ClassConventionRule)
            assertEquals(expected, discovered.descriptor.condition)
        }

        val composite = discoverSingleRule(
            classConventionRule(
                "areNotEnums()",
                "beInterfaces().andShould().haveSimpleNameEndingWith(\"Mapper\").andShould().beAnnotatedWith(\"com.example.Mapper\")",
            ),
        )
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.And(
                    ConditionExpr.BeInterfaces(required = true),
                    ConditionExpr.HaveSimpleNameEndingWith("Mapper", required = true),
                ),
                ConditionExpr.BeAnnotatedWith("com.example.Mapper", required = true),
            ),
            composite.descriptor.condition,
        )
    }

    fun testUnsupportedClassSiblingMakesWholeFallbackMetadataOnly() {
        val discovered = discoverSingleRule(
            classConventionRule(
                "areEnums()",
                "beInterfaces().andShould().beAnnotatedWith(annotationType())",
            ),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnsupportedArgument("beAnnotatedWith", 0, "helper call"), discovered.unsupportedReason())
    }

    fun testUnresolvedClassLiteralMakesWholeFallbackMetadataOnly() {
        val discovered = discoverSingleRule(
            classConventionRule(
                "areNotEnums()",
                "beAnnotatedWith(com.example.Missing.class)",
            ),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("beAnnotatedWith", "com.example.Missing"), discovered.unsupportedReason())
    }

    fun testUnresolvedAssignableTargetMakesWholeFallbackMetadataOnly() {
        val discovered = discoverSingleRule(
            classConventionRule(
                "areNotEnums()",
                "beAssignableTo(\"com.example.Missing\")",
            ),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("beAssignableTo", "com.example.Missing"), discovered.unsupportedReason())
    }

    /** The type-bearing shapes that exact handlers once owned stay metadata-only with the unresolved class literal. */
    fun testUnresolvedClassLiteralsKeepEveryTypeBearingFormerExactHandlerShapeMetadataOnly() {
        val file = configureJava(testData("archrules/exactUnresolvedClassLiterals.java"))
        val expectedCases = mapOf(
            "unresolved_forbidden_annotation" to UnsupportedReason.UnresolvedSymbol("beAnnotatedWith", "com.example.missing.Forbidden"),
            "unresolved_annotation_exclusivity" to UnsupportedReason.UnresolvedSymbol("areAnnotatedWith", "com.example.missing.Required"),
            "unresolved_interface_assignability" to UnsupportedReason.UnresolvedSymbol("beAssignableTo", "com.example.missing.Base"),
            "unresolved_class_meta_annotation" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "com.example.missing.Proxy"),
            "unresolved_method_meta_annotation" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "com.example.missing.Proxy"),
        )

        val sources = ArchRuleSourceFinder.findInFile(file).associateBy { it.ruleName }
        assertEquals(expectedCases.keys, sources.keys)
        expectedCases.forEach { (ruleName, expectedReason) ->
            val source = sources.getValue(ruleName) as ArchRuleSource
            val discovered = ArchRuleParser.discover(source) ?: error("Expected discovered rule")
            assertNull(discovered.liveRule)
            assertEquals(expectedReason, (discovered.descriptor.supportStatus as SupportStatus.Unsupported).reason)
        }
    }

    fun testDynamicClassPredicateArgumentMakesWholeFallbackMetadataOnly() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    static String dynamicPackage = "..service..";
                    @ArchTest static final ArchRule dynamic_predicate = classes().that()
                            .resideInAnyPackage("..api..", dynamicPackage)
                            .should().beEnums();
                }
            """.trimIndent(),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list must be the only argument"), discovered.unsupportedReason())
    }

    fun testParsesExactNoClassesCodeAccessRules() {
        val callRule = parseSingleRule(
            exactRule(
                "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.CallMethod("java.lang.Throwable", "printStackTrace", emptyList()),
            callRule.condition,
        )
        assertEquals(PredicateExpr.All, callRule.predicate)
        assertEquals(RulePolarity.NEGATIVE, callRule.polarity)
        assertEquals(ConditionEvidence.CODE_ACCESS, callRule.conditionEvidence)

        val fieldsRule = parseSingleRule(
            exactRule(
                "noClasses().should().accessField(java.lang.System.class, \"out\")" +
                    ".orShould().accessField(java.lang.System.class, \"err\")",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.Or(
                ConditionExpr.AccessField("java.lang.System", "out"),
                ConditionExpr.AccessField("java.lang.System", "err"),
            ),
            fieldsRule.condition,
        )
        assertEquals(ConditionEvidence.CODE_ACCESS, fieldsRule.conditionEvidence)
    }

    /** Issue #160: the `that()` section of a code access rule is parsed by the class selector parser of the convention path. */
    fun testParsesCodeAccessRulesWithClassSelectors() {
        myFixture.addFileToProject("com/example/acc/Base.java", "package com.example.acc; public class Base { public static void sm() {} }")
        myFixture.addFileToProject("com/example/acc/Aggregate.java", "package com.example.acc; public @interface Aggregate {}")
        val callBase = "callMethod(com.example.acc.Base.class, \"sm\")"
        val domain = PredicateExpr.ResideInPackages(listOf("..domain.."))
        val aggregate = PredicateExpr.AreAnnotatedWith("com.example.acc.Aggregate")
        val cases = listOf(
            "noClasses().that().resideInAPackage(\"..domain..\").should().$callBase" to domain,
            "noClasses().that().areAnnotatedWith(com.example.acc.Aggregate.class).should().$callBase" to aggregate,
            "noClasses().that().resideInAPackage(\"..domain..\").and().areAnnotatedWith(com.example.acc.Aggregate.class).should().$callBase" to
                PredicateExpr.And(domain, aggregate),
            "noClasses().that().resideInAPackage(\"..domain..\").or().haveSimpleNameEndingWith(\"Service\").should().$callBase" to
                PredicateExpr.Or(domain, PredicateExpr.HaveSimpleNameEndingWith("Service")),
        )

        cases.forEach { (initializer, expectedPredicate) ->
            val discovered = discoverSingleRule(exactRule(initializer, "noClasses"))
            val rule = discovered.liveRule as? ClassConventionRule ?: error("$initializer: ${discovered.descriptor.supportStatus}")
            assertEquals(initializer, expectedPredicate, rule.predicate)
            assertEquals(initializer, ConditionExpr.CallMethod("com.example.acc.Base", "sm", emptyList()), rule.condition)
            assertEquals(initializer, RulePolarity.NEGATIVE, rule.polarity)
            assertEquals(initializer, ConditionEvidence.CODE_ACCESS, rule.conditionEvidence)
            assertEquals(initializer, SupportStatus.Supported, discovered.descriptor.supportStatus)
            assertEquals(initializer, expectedPredicate, discovered.descriptor.predicate)
        }
    }

    /** A selector takes the arguments that the convention path takes, and an `andShould()` condition keeps it. */
    fun testCodeAccessSelectorAcceptsConstantPackagesWithCombinedConditions() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                class ArchitectureRules {
                    private static final String[] DOMAIN_PACKAGES = {"..domain..", "..model.."};
                    @ArchTest static final ArchRule rule = noClasses().that().resideInAnyPackage(DOMAIN_PACKAGES)
                            .should().callMethod(java.lang.Throwable.class, "printStackTrace")
                            .andShould().accessField(java.lang.System.class, "out");
                }
            """.trimIndent(),
        ) as ClassConventionRule

        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..", "..model..")), rule.predicate)
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.CallMethod("java.lang.Throwable", "printStackTrace", emptyList()),
                ConditionExpr.AccessField("java.lang.System", "out"),
            ),
            rule.condition,
        )
        assertEquals(ConditionEvidence.CODE_ACCESS, rule.conditionEvidence)
    }

    /** Any selector leaf that the convention path does not support keeps the whole code access rule metadata-only. */
    fun testCodeAccessRulesWithUnsupportedSelectorsStayMetadataOnly() {
        myFixture.addFileToProject("com/example/acc/Base.java", "package com.example.acc; public class Base { public static void sm() {} }")
        val callBase = "should().callMethod(com.example.acc.Base.class, \"sm\")"
        assertReasons(
            listOf(
                ReasonCase(
                    "unsupported-leaf-mixed-in",
                    "noClasses().that().resideInAPackage(\"..domain..\").and().belongToAnyOf(com.example.acc.Base.class).$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedCall("belongToAnyOf", 4, UnsupportedCallKind.UNKNOWN_METHOD),
                ),
                ReasonCase(
                    "unsupported-leaf-alone",
                    "noClasses().that().doNotBelongToAnyOf(com.example.acc.Base.class).$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedCall("doNotBelongToAnyOf", 2, UnsupportedCallKind.UNKNOWN_METHOD),
                ),
                ReasonCase(
                    "invalid-package-identifier",
                    "noClasses().that().resideInAPackage(\"..domain...\").$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedArgument(
                        "resideInAPackage",
                        0,
                        "invalid package identifier '..domain...': ${PackagePattern.invalidReason("..domain...")}",
                    ),
                ),
                ReasonCase(
                    "unresolved-annotation",
                    "noClasses().that().areAnnotatedWith(com.example.Missing.class).$callBase",
                    "noClasses",
                    UnsupportedReason.UnresolvedSymbol("areAnnotatedWith", "com.example.Missing"),
                ),
                ReasonCase(
                    "dynamic-package",
                    "noClasses().that().resideInAPackage(dynamicPackage).$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "dynamic reference"),
                ),
                ReasonCase(
                    "dangling-operator",
                    "noClasses().that().resideInAPackage(\"..domain..\").and().$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedCall("and", 3, UnsupportedCallKind.INCOMPLETE_CHAIN),
                ),
                ReasonCase(
                    "positive-form-with-selector",
                    "classes().that().resideInAPackage(\"..domain..\").$callBase",
                    "classes",
                    UnsupportedReason.UnsupportedCall("callMethod", 4, UnsupportedCallKind.UNSUPPORTED_POLARITY),
                ),
            ),
        )
    }

    /** The descriptor that the Rule Overview shows is the one that the code access rules had before they were class conventions. */
    fun testCodeAccessRuleDescriptorShowsTheConditionTreeWithNegativePolarity() {
        val discovered = discoverSingleRule(
            exactRule(
                "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")" +
                    ".andShould().accessField(java.lang.System.class, \"out\").because(\"use a logger\")",
                "noClasses",
            ),
        )
        val expectedCondition = ConditionExpr.And(
            ConditionExpr.CallMethod("java.lang.Throwable", "printStackTrace", emptyList()),
            ConditionExpr.AccessField("java.lang.System", "out"),
        )
        assertEquals(expectedCondition, (discovered.liveRule as ClassConventionRule).condition)
        assertEquals("use a logger", discovered.liveRule.reason)
        with(discovered.descriptor) {
            assertEquals(SubjectKind.Classes, subject)
            assertEquals(PredicateExpr.All, predicate)
            assertEquals(expectedCondition, condition)
            assertEquals(RulePolarity.NEGATIVE, polarity)
            assertEquals("use a logger", reason)
            assertEquals(SupportStatus.Supported, supportStatus)
        }
    }

    /**
     * Only a negative rule whose leaves are all code access leaves is matched access by access, and only a rule whose
     * condition is a single dependency leaf, in the polarity that the leaf takes, is matched dependency by dependency; the
     * parser builds no other one.
     */
    fun testConditionEvidenceSeparatesDeclarationCodeAccessAndDependencyConditions() {
        val codeAccess = parseSingleRule(codeAccessRule()) as ClassConventionRule
        val declaration = parseSingleRule(classConventionRule("areNotEnums()", "beInterfaces()")) as ClassConventionRule
        val dependency = parseSingleRule(packageDependencyBanRule()) as ClassConventionRule

        assertEquals(ConditionEvidence.CODE_ACCESS, codeAccess.conditionEvidence)
        assertEquals(ConditionEvidence.DECLARATION, declaration.conditionEvidence)
        assertEquals(ConditionEvidence.DEPENDENCY, dependency.conditionEvidence)
        assertEquals(ConditionEvidence.DECLARATION, declaration.copy(polarity = RulePolarity.NEGATIVE).conditionEvidence)
        assertNull(codeAccess.copy(polarity = RulePolarity.POSITIVE).conditionEvidence)
        assertNull(codeAccess.copy(condition = ConditionExpr.Or(codeAccess.condition, declaration.condition)).conditionEvidence)
        assertNull(dependency.copy(polarity = RulePolarity.POSITIVE).conditionEvidence)
        DependencyKind.entries.forEach { kind ->
            val only = dependency.copy(condition = ConditionExpr.Dependency(kind, DependencyMode.ONLY, PredicateExpr.AreInterfaces(true)))
            assertNull(only.conditionEvidence)
            assertEquals(ConditionEvidence.DEPENDENCY, only.copy(polarity = RulePolarity.POSITIVE).conditionEvidence)
        }
        // The inspection evaluates the selector of a dependency rule on each class, so any selector is evaluable.
        assertEquals(ConditionEvidence.DEPENDENCY, dependency.copy(predicate = PredicateExpr.All).conditionEvidence)
        assertEquals(
            ConditionEvidence.DEPENDENCY,
            dependency.copy(predicate = PredicateExpr.And(dependency.predicate, PredicateExpr.AreEnums(false))).conditionEvidence,
        )
        assertNull(dependency.copy(condition = ConditionExpr.And(dependency.condition, declaration.condition)).conditionEvidence)
        assertNull(dependency.copy(condition = ConditionExpr.Or(dependency.condition, codeAccess.condition)).conditionEvidence)
        assertNull(dependency.copy(condition = ConditionExpr.Or(dependency.condition, dependency.condition)).conditionEvidence)
    }

    /** Every rule is a class, member, or layer convention; no rule type is left that only one rule shape produces. */
    fun testLiveRulesAreClassMemberOrLayerConventions() {
        assertEquals(
            setOf(ClassConventionRule::class.java, MemberConventionRule::class.java, LayerConventionRule::class.java),
            io.github.archunitlens.sealedLeaves(LiveArchRule::class.java),
        )
    }

    fun testParsesOrderedMethodAndConstructorSignaturesWithMixedBooleanOperators() {
        addSignatureCodeAccessTypeStubs()
        val methodRule = parseSingleRule(
            exactRule(
                "noClasses().should()" +
                    ".callMethod(org.slf4j.Logger.class, \"error\", java.lang.String.class, java.lang.Throwable.class)" +
                    ".orShould().callMethod(org.slf4j.Logger.class, \"warn\", java.lang.String.class, java.lang.Throwable.class)" +
                    ".andShould().callMethod(org.slf4j.Logger.class, \"info\", long.class, java.lang.Object[].class)",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.Or(
                    ConditionExpr.CallMethod(
                        "org.slf4j.Logger",
                        "error",
                        listOf("java.lang.String", "java.lang.Throwable"),
                    ),
                    ConditionExpr.CallMethod(
                        "org.slf4j.Logger",
                        "warn",
                        listOf("java.lang.String", "java.lang.Throwable"),
                    ),
                ),
                ConditionExpr.CallMethod(
                    "org.slf4j.Logger",
                    "info",
                    listOf("long", "java.lang.Object[]"),
                ),
            ),
            methodRule.condition,
        )

        val constructorRule = parseSingleRule(
            exactRule(
                "noClasses().should()" +
                    ".callConstructor(org.springframework.data.domain.PageImpl.class, java.util.List.class)" +
                    ".orShould().callConstructor(org.springframework.data.domain.PageImpl.class, " +
                    "java.util.List.class, org.springframework.data.domain.Pageable.class, long.class)",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.Or(
                ConditionExpr.CallConstructor(
                    "org.springframework.data.domain.PageImpl",
                    listOf("java.util.List"),
                ),
                ConditionExpr.CallConstructor(
                    "org.springframework.data.domain.PageImpl",
                    listOf("java.util.List", "org.springframework.data.domain.Pageable", "long"),
                ),
            ),
            constructorRule.condition,
        )
        val zeroArgumentConstructorRule = parseSingleRule(
            exactRule(
                "noClasses().should().callConstructor(org.springframework.data.domain.PageImpl.class)",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.CallConstructor("org.springframework.data.domain.PageImpl", emptyList()),
            zeroArgumentConstructorRule.condition,
        )
    }

    fun testSignatureAwareCodeAccessRequiresCompleteClassLiteralSchemas() {
        addSignatureCodeAccessTypeStubs()
        assertReasons(
            listOf(
                ReasonCase("schema-0", "noClasses().should().callMethod(org.slf4j.Logger.class)", "noClasses", UnsupportedReason.InvalidArity("callMethod", "at least 2", 1)),
                ReasonCase("schema-1", "noClasses().should().callMethod(org.slf4j.Logger.class, dynamicName, java.lang.String.class)", "noClasses", UnsupportedReason.UnsupportedArgument("callMethod", 1, "dynamic reference")),
                ReasonCase("schema-2", "noClasses().should().callMethod(org.slf4j.Logger.class, \"error\", dynamicType)", "noClasses", UnsupportedReason.UnsupportedArgument("callMethod", 2, "dynamic reference")),
                ReasonCase("schema-3", "noClasses().should().callMethod(\"org.slf4j.Logger\", \"error\", \"java.lang.String\")", "noClasses", UnsupportedReason.UnsupportedArgument("callMethod", 0, "string literal")),
                ReasonCase("schema-4", "noClasses().should().callConstructor()", "noClasses", UnsupportedReason.InvalidArity("callConstructor", "at least 1", 0)),
                ReasonCase("schema-5", "noClasses().should().callConstructor(org.springframework.data.domain.PageImpl.class, dynamicType)", "noClasses", UnsupportedReason.UnsupportedArgument("callConstructor", 1, "dynamic reference")),
                ReasonCase("schema-6", "noClasses().should().callConstructor(\"org.springframework.data.domain.PageImpl\", \"java.util.List\")", "noClasses", UnsupportedReason.UnsupportedArgument("callConstructor", 0, "string literal")),
                ReasonCase("schema-7", "noClasses().should().callMethod(long.class, \"valueOf\")", "noClasses", UnsupportedReason.UnsupportedArgument("callMethod", 0, "non-class owner")),
                ReasonCase("schema-8", "noClasses().should().callConstructor(java.lang.Object[].class)", "noClasses", UnsupportedReason.UnsupportedArgument("callConstructor", 0, "non-class owner")),
                ReasonCase("schema-9", "noClasses().should().callMethod(org.slf4j.Logger.class, \"error\", com.example.Missing.class)", "noClasses", UnsupportedReason.UnresolvedSymbol("callMethod", "com.example.Missing")),
                ReasonCase("schema-10", "noClasses().should().callConstructor(com.example.Missing.class, java.util.List.class)", "noClasses", UnsupportedReason.UnresolvedSymbol("callConstructor", "com.example.Missing")),
                ReasonCase("schema-11", "noClasses().should().callMethod(org.slf4j.Logger.class, \"error\").orShould(customCondition())", "noClasses", UnsupportedReason.InvalidArity("orShould", "0", 1)),
                ReasonCase("schema-12", "noClasses().should().callConstructorWhere(customPredicate())", "noClasses", UnsupportedReason.UnsupportedCall("callConstructorWhere", 2, UnsupportedCallKind.UNKNOWN_METHOD)),
            ),
        )
    }

    fun testParsesBoundedStaticClassFacts() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Transactional.java",
            "package com.example; public @interface Transactional {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/Composed.java",
            "package com.example; @Transactional public @interface Composed {}",
        )

        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.core.domain.JavaModifier;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                class ArchitectureRules {
                    private static final String[] UTIL_PACKAGES = {"..util..", "..support.."};
                    @ArchTest static final ArchRule rule = classes().that()
                            .resideInAnyPackage(UTIL_PACKAGES)
                            .and().areMetaAnnotatedWith(com.example.Transactional.class)
                            .should().beRecords().andShould().haveModifier(JavaModifier.FINAL);
                }
            """.trimIndent(),
        )

        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertEquals(
            PredicateExpr.And(
                PredicateExpr.ResideInPackages(listOf("..util..", "..support..")),
                PredicateExpr.AreMetaAnnotatedWith("com.example.Transactional", expected = true),
            ),
            discovered.descriptor.predicate,
        )
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.BeRecords(required = true),
                ConditionExpr.HaveModifier(ClassModifier.FINAL, required = true),
            ),
            discovered.descriptor.condition,
        )
    }

    fun testRejectsUnsafeStaticClassFactArgumentsPrecisely() {
        val cases = mapOf(
            "mutable" to """
                private static String[] PACKAGES = {"..util.."};
                @ArchTest static final ArchRule rule = classes().that().resideInAnyPackage(PACKAGES).should().beRecords();
            """,
            "crossFile" to """
                @ArchTest static final ArchRule rule = classes().that().resideInAnyPackage(com.example.Packages.VALUES).should().beRecords();
            """,
            "helper" to """
                private static final String[] PACKAGES = helper();
                @ArchTest static final ArchRule rule = classes().that().resideInAnyPackage(PACKAGES).should().beRecords();
            """,
            "sameNameHelperEscape" to """
                private static final String[] PACKAGES = {"..util.."};
                static { resideInAnyPackage(PACKAGES); }
                private static void resideInAnyPackage(String[] values) {}
                @ArchTest static final ArchRule rule = classes().that().resideInAnyPackage(PACKAGES).should().beRecords();
            """,
            "foreignModifier" to """
                @ArchTest static final ArchRule rule = classes().should().haveModifier(com.example.JavaModifier.FINAL);
            """,
            "unsupportedModifier" to """
                @ArchTest static final ArchRule rule = classes().should().haveModifier(com.tngtech.archunit.core.domain.JavaModifier.VOLATILE);
            """,
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/Packages.java",
            "package com.example; public class Packages { public static final String[] VALUES = {\"..util..\"}; }",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/JavaModifier.java",
            "package com.example; public enum JavaModifier { FINAL }",
        )

        cases.forEach { (name, body) ->
            val discovered = discoverSingleRule(
                """
                    import com.tngtech.archunit.junit.ArchTest;
                    import com.tngtech.archunit.lang.ArchRule;
                    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                    class ArchitectureRules {
                        $body
                        private static String[] helper() { return null; }
                    }
                """.trimIndent(),
            )
            assertNull("$name must stay metadata-only", discovered.liveRule)
            // Type-level on purpose: the detail text of each static-fact rejection is not part of this contract
            // and these rows are rejected by the argument check of the class convention, before any leaf is converted.
            assertTrue(
                "$name reason must identify the unsupported argument",
                (discovered.descriptor.supportStatus as SupportStatus.Unsupported).reason is UnsupportedReason.UnsupportedArgument,
            )
        }
    }

    fun testRejectsStaticPackageArraysMutatedElsewhereInTheirEnclosingNest() {
        val cases = mapOf(
            "enclosing" to """
                class ArchitectureRules {
                    static class NestedRules {
                        private static final String[] PACKAGES = {"..util.."};
                        @ArchTest static final ArchRule rule = classes().that()
                                .resideInAnyPackage(PACKAGES).should().beRecords();
                    }
                    static { NestedRules.PACKAGES[0] = "..changed.."; }
                }
            """,
            "sibling" to """
                class ArchitectureRules {
                    static class NestedRules {
                        private static final String[] PACKAGES = {"..util.."};
                        @ArchTest static final ArchRule rule = classes().that()
                                .resideInAnyPackage(PACKAGES).should().beRecords();
                    }
                    static class Mutator {
                        static { NestedRules.PACKAGES[0] = "..changed.."; }
                    }
                }
            """,
        )

        cases.forEach { (name, code) ->
            val discovered = discoverSingleRule(
                """
                    import com.tngtech.archunit.junit.ArchTest;
                    import com.tngtech.archunit.lang.ArchRule;
                    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                    $code
                """.trimIndent(),
            )

            assertNull("$name nest mutation must stay metadata-only", discovered.liveRule)
            // Type-level on purpose: the detail text of the static-fact rejection is not part of this contract
            // and these rows are rejected by the argument check of the class convention, before any leaf is converted.
            assertTrue(
                "$name nest mutation must identify the unsupported argument",
                (discovered.descriptor.supportStatus as SupportStatus.Unsupported).reason is UnsupportedReason.UnsupportedArgument,
            )
        }
    }

    fun testAllowsStaticPackageArrayWithSameNamedSiblingField() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                class ArchitectureRules {
                    static class NestedRules {
                        private static final String[] PACKAGES = {"..util.."};
                        @ArchTest static final ArchRule rule = classes().that()
                                .resideInAnyPackage(PACKAGES).should().beRecords();
                    }
                    static class Sibling {
                        private static final String[] PACKAGES = {"..other.."};
                        static { PACKAGES[0] = "..changed.."; }
                    }
                }
            """.trimIndent(),
        )

        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertNotNull(discovered.liveRule)
    }

    fun testUnresolvedMetaAnnotationAndUnsupportedSiblingStayMetadataOnly() {
        val unresolved = discoverSingleRule(
            classConventionRule(
                "areMetaAnnotatedWith(\"com.example.missing.Transactional\")",
                "beRecords()",
            ),
        )
        assertNull(unresolved.liveRule)
        assertEquals(
            UnsupportedReason.UnresolvedSymbol("areMetaAnnotatedWith", "com.example.missing.Transactional"),
            (unresolved.descriptor.supportStatus as SupportStatus.Unsupported).reason,
        )

        val sibling = discoverSingleRule(
            classConventionRule(
                "areRecords().and().haveSimpleNameMatching(\".*\")",
                "haveModifier(com.tngtech.archunit.core.domain.JavaModifier.FINAL)",
            ),
        )
        assertNull(sibling.liveRule)
        assertEquals(
            UnsupportedReason.UnsupportedCall("haveSimpleNameMatching", 4, UnsupportedCallKind.UNKNOWN_METHOD),
            (sibling.descriptor.supportStatus as SupportStatus.Unsupported).reason,
        )
    }

    fun testUnsupportedReasonsNameTheActualCauseByValue() {
        myFixture.addFileToProject(
            "com/example/acc/Base.java",
            "package com.example.acc; public class Base { public void sm() {} }",
        )
        val cases = listOf(
            ReasonCase(
                "unsupported-selector-with-resolved-owner",
                "noClasses().that().belongToAnyOf(com.example.acc.Base.class).should().callMethod(com.example.acc.Base.class, \"sm\")",
                "noClasses",
                UnsupportedReason.UnsupportedCall("belongToAnyOf", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            ReasonCase(
                "positive-form-with-resolved-owner",
                "classes().should().callMethod(com.example.acc.Base.class, \"sm\")",
                "classes",
                UnsupportedReason.UnsupportedCall("callMethod", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
            ),
            ReasonCase(
                "unresolved-owner-control",
                "noClasses().should().callMethod(com.example.Missing.class, \"sm\")",
                "noClasses",
                UnsupportedReason.UnresolvedSymbol("callMethod", "com.example.Missing"),
            ),
            ReasonCase(
                "selector-with-unresolved-owner-control",
                "noClasses().that().resideInAPackage(\"..domain..\").should().callMethod(com.example.Missing.class, \"sm\")",
                "noClasses",
                UnsupportedReason.UnresolvedSymbol("callMethod", "com.example.Missing"),
            ),
            // belongToAnyOf() has no row, so the call itself blocks the rule and its argument is never read.
            ReasonCase(
                "unresolved-literal-in-a-call-without-a-row",
                "noClasses().that().belongToAnyOf(com.example.Missing.class).should()" +
                    ".callMethod(com.example.acc.Base.class, \"sm\")",
                "noClasses",
                UnsupportedReason.UnsupportedCall("belongToAnyOf", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            ReasonCase(
                "dependency-condition-after-code-access-condition",
                "noClasses().should().callMethod(com.example.acc.Base.class, \"sm\")" +
                    ".orShould().dependOnClassesThat().belongToAnyOf(com.example.Missing.class)",
                "noClasses",
                UnsupportedReason.UnsupportedCall("dependOnClassesThat", 4, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
            ),
            ReasonCase(
                "positive-form-jdk-owner",
                "classes().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")",
                "classes",
                UnsupportedReason.UnsupportedCall("callMethod", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
            ),
            ReasonCase(
                "unsupported-selector-field-access",
                "noClasses().that().doNotBelongToAnyOf(java.lang.System.class).should().accessField(java.lang.System.class, \"out\")",
                "noClasses",
                UnsupportedReason.UnsupportedCall("doNotBelongToAnyOf", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            ReasonCase(
                "foreign-sibling-condition",
                "noClasses().should().accessField(java.lang.System.class, \"out\").orShould().bePublic()",
                "noClasses",
                UnsupportedReason.UnsupportedCall("bePublic", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION),
            ),
            ReasonCase(
                "lambda-sibling-condition",
                "noClasses().should().accessField(java.lang.System.class, \"out\").orShould((item, events) -> {})",
                "noClasses",
                UnsupportedReason.InvalidArity("orShould", "0", 1),
            ),
            ReasonCase(
                "unresolved-parameter-type",
                "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\", String.class)",
                "noClasses",
                UnsupportedReason.UnresolvedSymbol("callMethod", "String"),
            ),
            ReasonCase(
                "unresolved-field-owner",
                "noClasses().should().accessField(com.example.Missing.class, \"out\")",
                "noClasses",
                UnsupportedReason.UnresolvedSymbol("accessField", "com.example.Missing"),
            ),
            ReasonCase("methods-subject", "methods().should().beInterfaces()", "methods", UnsupportedReason.UnsupportedCall("beInterfaces", 2, UnsupportedCallKind.UNSUPPORTED_AT_POSITION)),
            ReasonCase(
                "constructors-subject",
                "constructors().should().beFinal()",
                "constructors",
                UnsupportedReason.UnsupportedCall("beFinal", 2, UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT),
            ),
        )

        assertReasons(cases)
    }

    private fun DiscoveredArchRule.unsupportedReason(): UnsupportedReason = (descriptor.supportStatus as SupportStatus.Unsupported).reason

    private fun assertReasons(cases: List<ReasonCase>) {
        val mismatches = cases.mapNotNull { case ->
            val discovered = discoverSingleRule(exactRule(case.initializer, case.entryPoint))
            val actual = (discovered.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason
            if (discovered.liveRule == null && actual == case.expected) {
                null
            } else {
                "${case.id}: expected ${case.expected} but was $actual (liveRule=${discovered.liveRule})"
            }
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private class ReasonCase(
        val id: String,
        val initializer: String,
        val entryPoint: String,
        val expected: UnsupportedReason,
    )

    /**
     * A dependency condition makes a chain a dependency rule; its arguments then give the reason of the first call that
     * [ArchRuleParser] cannot read, before any package identifier is checked.
     */
    fun testDependencyRuleReportsArgumentReasonsInChainOrder() {
        assertReasons(
            listOf(
                ReasonCase(
                    "ban-entry-point-arity",
                    "noClasses(\"x\").that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
                        ".resideInAPackage(\"..adapter..\")",
                    "noClasses",
                    UnsupportedReason.InvalidArity("noClasses", "0", 1),
                ),
                ReasonCase(
                    "ban-target-lambda",
                    "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
                        ".resideInAPackage(s -> s)",
                    "noClasses",
                    UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "lambda"),
                ),
                ReasonCase(
                    "ban-condition-arity",
                    "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat(\"x\")" +
                        ".resideInAPackage(\"..adapter..\")",
                    "noClasses",
                    UnsupportedReason.InvalidArity("dependOnClassesThat", "0", 1),
                ),
            ),
        )
        val dynamicTargetAfterInvalidSource = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                class ArchitectureRules {
                    static String dynamicPackage = "..adapter..";
                    @ArchTest static final ArchRule rule = noClasses().that().resideInAPackage("com...domain")
                            .should().dependOnClassesThat().resideInAnyPackage("..adapter..", dynamicPackage);
                }
            """.trimIndent(),
        )
        assertNull(dynamicTargetAfterInvalidSource.liveRule)
        // The target reads its arguments as a selector does, where a package list is literals or one constant array.
        assertEquals(
            UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list must be the only argument"),
            dynamicTargetAfterInvalidSource.unsupportedReason(),
        )
    }

    /**
     * A dependency condition makes a class rule a dependency rule whatever its selector, and its target is one class
     * predicate row, read like a selector leaf.
     */
    fun testDependencyRulesTakeAnyClassSelectorAndAnyClassPredicateTarget() {
        val codeAccess = discoverSingleRule(codeAccessRule())
        assertEquals(ConditionEvidence.CODE_ACCESS, (codeAccess.liveRule as? ClassConventionRule)?.conditionEvidence)
        val declaration = discoverSingleRule(exactRule("classes().should().beEnums()", "classes"))
        assertEquals(ConditionEvidence.DECLARATION, (declaration.liveRule as? ClassConventionRule)?.conditionEvidence)

        val domain = PredicateExpr.ResideInPackages(listOf("..domain.."))
        val adapter = PredicateExpr.ResideInPackages(listOf("..adapter.."))
        listOf(
            Triple("noClasses().should().dependOnClassesThat().resideInAPackage(\"..adapter..\")", PredicateExpr.All, adapter),
            Triple(
                "noClasses().that().haveSimpleNameEndingWith(\"Service\").should().dependOnClassesThat().resideInAPackage(\"..adapter..\")",
                PredicateExpr.HaveSimpleNameEndingWith("Service"),
                adapter,
            ),
            Triple(
                "noClasses().that().resideInAPackage(\"..domain..\").or().areInterfaces().should().dependOnClassesThat()" +
                    ".haveSimpleNameEndingWith(\"Adapter\")",
                PredicateExpr.Or(domain, PredicateExpr.AreInterfaces(true)),
                PredicateExpr.HaveSimpleNameEndingWith("Adapter"),
            ),
            Triple(
                "noClasses().that().resideInAPackage(\"..domain..\").and().areNotInterfaces().should().dependOnClassesThat()" +
                    ".areAnnotatedWith(\"com.example.Legacy\")",
                PredicateExpr.And(domain, PredicateExpr.AreInterfaces(false)),
                PredicateExpr.AreAnnotatedWith("com.example.Legacy"),
            ),
            Triple(
                "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().resideOutsideOfPackages(\"..domain..\", \"java..\")",
                domain,
                PredicateExpr.ResideOutsideOfPackages(listOf("..domain..", "java..")),
            ),
        ).forEach { (initializer, selector, target) ->
            val rule = discoverSingleRule(exactRule(initializer, "noClasses")).liveRule.asDependencyRule
            assertNotNull(initializer, rule)
            assertEquals(initializer, selector, rule!!.predicate)
            assertEquals(initializer, ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, target), rule.condition)
            assertEquals(initializer, RulePolarity.NEGATIVE, rule.polarity)
        }
    }

    /** Issue #167: `accessClassesThat()` is a dependency condition of the access kind, with the same selectors and targets. */
    fun testAccessRulesTakeAnyClassSelectorAndAnyClassPredicateTarget() {
        val adapter = PredicateExpr.ResideInPackages(listOf("..adapter.."))
        listOf(
            Triple("noClasses().should().accessClassesThat().resideInAPackage(\"..adapter..\")", PredicateExpr.All, adapter),
            Triple(
                "noClasses().that().haveSimpleNameEndingWith(\"Service\").should().accessClassesThat().haveSimpleNameEndingWith(\"Adapter\")",
                PredicateExpr.HaveSimpleNameEndingWith("Service"),
                PredicateExpr.HaveSimpleNameEndingWith("Adapter"),
            ),
            Triple(
                "noClasses().that().resideInAPackage(\"..domain..\").and().areNotInterfaces().should().accessClassesThat()" +
                    ".areAnnotatedWith(\"com.example.Legacy\")",
                PredicateExpr.And(PredicateExpr.ResideInPackages(listOf("..domain..")), PredicateExpr.AreInterfaces(false)),
                PredicateExpr.AreAnnotatedWith("com.example.Legacy"),
            ),
        ).forEach { (initializer, selector, target) ->
            val rule = discoverSingleRule(exactRule(initializer, "noClasses")).liveRule.asDependencyRule
            assertNotNull(initializer, rule)
            assertEquals(initializer, selector, rule!!.predicate)
            assertEquals(initializer, ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ANY, target), rule.condition)
            assertEquals(initializer, RulePolarity.NEGATIVE, rule.polarity)
        }
    }

    /** Issue #167: the `only` conditions are positive rules, with the selectors and targets of the other dependency rules. */
    fun testOnlyRulesTakeAnyClassSelectorAndAnyClassPredicateTarget() {
        val domain = PredicateExpr.ResideInPackages(listOf("..domain.."))
        listOf(
            Triple(
                "classes().that().resideInAPackage(\"..domain..\").should().onlyDependOnClassesThat().resideInAnyPackage(\"..domain..\", \"java..\")",
                domain,
                ConditionExpr.Dependency(
                    DependencyKind.DEPEND_ON,
                    DependencyMode.ONLY,
                    PredicateExpr.ResideInPackages(listOf("..domain..", "java..")),
                ),
            ),
            Triple(
                "classes().should().onlyDependOnClassesThat().arePublic()",
                PredicateExpr.All,
                ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ONLY, PredicateExpr.HaveVisibility(ClassVisibility.PUBLIC, true)),
            ),
            Triple(
                "classes().that().resideInAPackage(\"..domain..\").and().areNotInterfaces().should().onlyAccessClassesThat()" +
                    ".areNotAnnotatedWith(\"com.example.Legacy\")",
                PredicateExpr.And(domain, PredicateExpr.AreInterfaces(false)),
                ConditionExpr.Dependency(
                    DependencyKind.ACCESS,
                    DependencyMode.ONLY,
                    PredicateExpr.AreNotAnnotatedWith("com.example.Legacy"),
                ),
            ),
        ).forEach { (initializer, selector, condition) ->
            val rule = discoverSingleRule(exactRule(initializer, "classes")).liveRule.asDependencyRule
            assertNotNull(initializer, rule)
            assertEquals(initializer, selector, rule!!.predicate)
            assertEquals(initializer, condition, rule.condition)
            assertEquals(initializer, RulePolarity.POSITIVE, rule.polarity)
        }
    }

    /**
     * A target joined to another leaf, a dependency condition with another condition, a dependency condition without a
     * target, a target that is no class predicate row, and a rule of a polarity that the row does not take stay
     * metadata-only, with the call that blocks them.
     */
    fun testDependencyRulesOutsideTheSupportedShapesStayMetadataOnly() {
        fun call(
            name: String,
            index: Int,
            kind: UnsupportedCallKind,
        ) = UnsupportedReason.UnsupportedCall(name, index, kind)
        mapOf(
            "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat()" +
                ".resideInAPackage(\"..adapter..\").andShould().beInterfaces()" to
                ("noClasses" to call("andShould", 6, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            "noClasses().should().dependOnClassesThat().areInterfaces().orShould().dependOnClassesThat().areEnums()" to
                ("noClasses" to call("orShould", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            // A dependency condition after another condition is left to the path of that condition.
            "noClasses().should().beAnnotatedWith(\"com.example.Marker\").andShould().dependOnClassesThat().areEnums()" to
                ("noClasses" to call("andShould", 3, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            "noClasses().should().dependOnClassesThat()" to
                ("noClasses" to call("dependOnClassesThat", 2, UnsupportedCallKind.INCOMPLETE_CHAIN)),
            "noClasses().should().dependOnClassesThat().beInterfaces()" to
                ("noClasses" to call("beInterfaces", 3, UnsupportedCallKind.UNSUPPORTED_AT_POSITION)),
            "classes().should().dependOnClassesThat().resideInAPackage(\"..adapter..\")" to
                ("classes" to call("dependOnClassesThat", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "classes().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().areInterfaces()" to
                ("classes" to call("dependOnClassesThat", 4, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "noClasses().should().accessClassesThat()" to
                ("noClasses" to call("accessClassesThat", 2, UnsupportedCallKind.INCOMPLETE_CHAIN)),
            "noClasses().should().accessClassesThat().areInterfaces().orShould().dependOnClassesThat().areEnums()" to
                ("noClasses" to call("orShould", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            "classes().should().accessClassesThat().resideInAPackage(\"..adapter..\")" to
                ("classes" to call("accessClassesThat", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "noClasses().should().onlyDependOnClassesThat().resideInAPackage(\"..adapter..\")" to
                ("noClasses" to call("onlyDependOnClassesThat", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "noClasses().that().resideInAPackage(\"..domain..\").should().onlyAccessClassesThat().areInterfaces()" to
                ("noClasses" to call("onlyAccessClassesThat", 4, UnsupportedCallKind.UNSUPPORTED_POLARITY)),
            "classes().should().onlyDependOnClassesThat()" to
                ("classes" to call("onlyDependOnClassesThat", 2, UnsupportedCallKind.INCOMPLETE_CHAIN)),
            "classes().should().onlyDependOnClassesThat().areInterfaces().andShould().bePublic()" to
                ("classes" to call("andShould", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
            "classes().should().onlyDependOnClassesThat().areInterfaces().orShould().onlyAccessClassesThat().areEnums()" to
                ("classes" to call("orShould", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)),
        ).forEach { (initializer, expected) ->
            val (entryPoint, reason) = expected
            val discovered = discoverSingleRule(exactRule(initializer, entryPoint))
            assertNull(initializer, discovered.liveRule)
            assertEquals(initializer, reason, discovered.unsupportedReason())
        }
    }

    /** The target reads a constant package array and a `JavaModifier` constant through the class rule's fact resolver. */
    fun testDependencyTargetReadsConstantPackageListsAndModifiers() {
        val discoveries = ArchRuleSourceFinder.findInFile(
            configureJava(
                """
                    import com.tngtech.archunit.core.domain.JavaModifier;
                    import com.tngtech.archunit.junit.ArchTest;
                    import com.tngtech.archunit.lang.ArchRule;
                    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                    class ArchitectureRules {
                        private static final String[] ADAPTERS = {"..adapter..", "..web.."};
                        @ArchTest static final ArchRule packages = noClasses().should().dependOnClassesThat().resideInAnyPackage(ADAPTERS);
                        @ArchTest static final ArchRule modifier = noClasses().should().dependOnClassesThat().haveModifier(JavaModifier.FINAL);
                    }
                """.trimIndent(),
            ),
        ).associate { it.ruleName to ArchRuleParser.discover(it)?.liveRule }

        assertEquals(listOf("..adapter..", "..web.."), discoveries.getValue("packages").dependencyTargetPackagePatterns)
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.HaveModifier(ClassModifier.FINAL, expected = true)),
            (discoveries.getValue("modifier").asDependencyRule)?.condition,
        )
    }

    fun testMixedLiteralAndDynamicExactArgumentsStayMetadataOnly() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                class ArchitectureRules {
                    static String dynamicPackage = "..adapter..";
                    @ArchTest static final ArchRule rule = noClasses().that()
                            .resideInAnyPackage("..domain..", dynamicPackage)
                            .should().dependOnClassesThat().resideInAPackage("..adapter..");
                }
            """.trimIndent(),
        )

        assertNull(discovered.liveRule)
        // The selector of a dependency rule is read as that of any class rule, which takes literals or one constant array.
        assertEquals(UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list must be the only argument"), discovered.unsupportedReason())
    }

    fun testParsesPositiveMethodAndConstructorDeclarationConventions() {
        addMemberConventionStubs()
        val file = configureJava(testData("archrules/methodConstructorConventions.java"))
        val discoveries = ArchRuleSourceFinder.findInFile(file)
            .mapNotNull(ArchRuleParser::discover)
            .associateBy { it.ruleName }

        val constructorRule = discoveries.getValue("utility_constructors_are_private").liveRule as? MemberConventionRule
        assertEquals(MemberSubjectKind.Constructors, constructorRule?.subject)
        assertEquals(MemberConditionExpr.BePrivate, constructorRule?.condition)
        assertEquals(
            MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..util.."))),
            constructorRule?.predicate,
        )

        val staticMethodRule = discoveries.getValue("utility_methods_are_static").liveRule as? MemberConventionRule
        assertEquals(MemberSubjectKind.Methods, staticMethodRule?.subject)
        assertEquals(MemberConditionExpr.BeStatic, staticMethodRule?.condition)
        assertEquals(RulePolarity.POSITIVE, staticMethodRule?.polarity)
        assertEquals(RulePolarity.POSITIVE, discoveries.getValue("utility_methods_are_static").descriptor.polarity)

        val returnTypeRule = discoveries.getValue("controller_mappings_return_response_entity").liveRule as? MemberConventionRule
        assertEquals(
            MemberConditionExpr.HaveRawReturnType("com.example.ResponseEntity"),
            returnTypeRule?.condition,
        )
        assertEquals(
            MemberPredicateExpr.And(
                MemberPredicateExpr.IsAnnotatedWith("com.example.RequestMapping", metaAnnotated = true),
                MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreAnnotatedWith("com.example.RestController")),
            ),
            returnTypeRule?.predicate,
        )
    }

    fun testConstructorEntryPointArgumentsStayMetadataOnly() {
        val file = configureJava(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;

                class ArchitectureRules {
                    static String dynamicPackage = "..util..";
                    static String dynamicPackage() { return dynamicPackage; }

                    @ArchTest static final ArchRule ordinary = constructors().that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule dynamic = constructors(dynamicPackage).that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule helper = constructors(dynamicPackage()).that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule literal = constructors("..util..").that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                }
            """.trimIndent(),
        )
        val discoveries = ArchRuleSourceFinder.findInFile(file)
            .mapNotNull(ArchRuleParser::discover)
            .associateBy { it.ruleName }

        assertTrue(discoveries.getValue("ordinary").liveRule is MemberConventionRule)
        assertEquals(SupportStatus.Supported, discoveries.getValue("ordinary").descriptor.supportStatus)

        listOf("dynamic", "helper", "literal").forEach { ruleName ->
            val discovered = discoveries.getValue(ruleName)
            assertNull(discovered.liveRule)
            assertEquals(
                SupportStatus.Unsupported(UnsupportedReason.InvalidArity("constructors", "0", 1)),
                discovered.descriptor.supportStatus,
            )
        }
    }

    fun testPositiveMemberConventionRejectsUnresolvedAndUnsupportedSiblingsAsWholeRule() {
        addMemberConventionStubs()
        assertReasons(
            listOf(
                ReasonCase(
                    "member-0",
                    "methods().that().areMetaAnnotatedWith(com.example.Missing.class).should().beStatic()",
                    "methods",
                    UnsupportedReason.UnresolvedSymbol("areMetaAnnotatedWith", "com.example.Missing"),
                ),
                ReasonCase(
                    "member-1",
                    "methods().that().areDeclaredInClassesThat().resideInAPackage(utilityPackage).should().beStatic()",
                    "methods",
                    UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "dynamic reference"),
                ),
                ReasonCase(
                    "member-2",
                    "methods().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\")" + ".and().haveRawType(com.example.ResponseEntity.class).should().beStatic()",
                    "methods",
                    UnsupportedReason.UnsupportedCall("haveRawType", 5, UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT),
                ),
                ReasonCase(
                    "member-3",
                    "methods().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\")" + ".should().beStatic().orShould().haveRawType(com.example.ResponseEntity.class)",
                    "methods",
                    UnsupportedReason.UnsupportedCall("haveRawType", 7, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
                ),
                ReasonCase(
                    "member-4",
                    "methods().that().should().beStatic()",
                    "methods",
                    UnsupportedReason.UnsupportedCall("that", 1, UnsupportedCallKind.INCOMPLETE_CHAIN),
                ),
                ReasonCase(
                    "member-5",
                    "constructors().that().areStatic().should().bePrivate()",
                    "constructors",
                    UnsupportedReason.UnsupportedCall("areStatic", 2, UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT),
                ),
                ReasonCase(
                    "member-6",
                    "constructors().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\")" + ".should().bePrivate(helper())",
                    "constructors",
                    UnsupportedReason.InvalidArity("bePrivate", "0", 1),
                ),
            ),
        )
    }

    private fun packageDependencyBanRule(): String = exactRule(
        "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().resideInAPackage(\"..adapter..\")",
        "noClasses",
    )

    private fun codeAccessRule(): String = exactRule(
        "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")",
        "noClasses",
    )

    fun testParsesNegativeFieldRuleWithRootPolarity() {
        val rule = parseSingleRule(
            exactRule("noFields().should().beAnnotatedWith(com.example.Value.class)", "noFields"),
        ) as MemberConventionRule

        assertEquals(MemberSubjectKind.Fields, rule.subject)
        assertEquals(RulePolarity.NEGATIVE, rule.polarity)
        assertEquals(MemberConditionExpr.BeAnnotatedWith("com.example.Value", false, true), rule.condition)
    }

    fun testParsesNegativeMethodDeclaringClassAndOrConditionTree() {
        val rule = parseSingleRule(
            exactRule(
                "noMethods().that().areDeclaredInClassesThat().implement(com.example.QueryModel.class)" +
                    ".should().haveNameMatching(\"^set[A-Z].*\").orShould().beStatic()",
                "noMethods",
            ),
        ) as MemberConventionRule

        assertEquals(MemberSubjectKind.Methods, rule.subject)
        assertEquals(RulePolarity.NEGATIVE, rule.polarity)
        assertTrue(rule.predicate is MemberPredicateExpr.DeclaredInClasses)
        assertTrue(rule.condition is MemberConditionExpr.Or)
    }

    /** The acceptance examples of issue #159. */
    fun testParsesPositiveMethodAndFieldVisibilityRules() {
        val methods = parseSingleRule(
            exactRule("methods().that().areDeclaredInClassesThat().resideInAPackage(\"..api..\").should().bePublic()", "methods"),
        ) as MemberConventionRule
        assertEquals(MemberSubjectKind.Methods, methods.subject)
        assertEquals(RulePolarity.POSITIVE, methods.polarity)
        assertEquals(MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..api.."), packageList = false)), methods.predicate)
        assertEquals(MemberConditionExpr.HaveModifier("public", required = true), methods.condition)

        val fields = parseSingleRule(
            exactRule("fields().that().areDeclaredInClassesThat().resideInAPackage(\"..domain..\").should().bePrivate()", "fields"),
        ) as MemberConventionRule
        assertEquals(MemberSubjectKind.Fields, fields.subject)
        assertEquals(RulePolarity.POSITIVE, fields.polarity)
        assertEquals(MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..domain.."), packageList = false)), fields.predicate)
        assertEquals(MemberConditionExpr.HaveModifier("private", required = true), fields.condition)
    }

    /** Every member entry point reads the same condition chain, joined from left to right (#159). */
    fun testParsesConditionTreesOfEveryMemberSubjectInBothPolarities() {
        val expected = MemberConditionExpr.And(
            MemberConditionExpr.Or(
                MemberConditionExpr.HaveModifier("public", required = true),
                MemberConditionExpr.HaveName("id", required = true),
            ),
            MemberConditionExpr.HaveModifier("protected", required = false),
        )
        val subjects = mapOf(
            "members" to MemberSubjectKind.Members,
            "fields" to MemberSubjectKind.Fields,
            "codeUnits" to MemberSubjectKind.CodeUnits,
            "methods" to MemberSubjectKind.Methods,
            "constructors" to MemberSubjectKind.Constructors,
        )
        subjects.forEach { (name, subject) ->
            listOf(name to RulePolarity.POSITIVE, "no${name.replaceFirstChar(Char::uppercase)}" to RulePolarity.NEGATIVE).forEach { (entryPoint, polarity) ->
                val discovery = discoverSingleRule(
                    exactRule("$entryPoint().should().bePublic().orShould().haveName(\"id\").andShould().notBeProtected()", entryPoint),
                )
                val rule = discovery.liveRule as? MemberConventionRule
                assertNotNull("$entryPoint: ${discovery.descriptor.supportStatus}", rule)
                assertEquals(entryPoint, subject, rule?.subject)
                assertEquals(entryPoint, polarity, rule?.polarity)
                assertEquals(entryPoint, MemberPredicateExpr.All, rule?.predicate)
                assertEquals(entryPoint, expected, rule?.condition)
            }
        }
    }

    fun testMalformedNegativeMemberRuleIsMetadataOnly() {
        val discovery = discoverSingleRule(exactRule("noFields().should().haveNameMatching(\"[\")", "noFields"))

        assertNull(discovery.liveRule)
        assertEquals(RulePolarity.NEGATIVE, discovery.descriptor.polarity)
    }

    fun testParsesTheMemberSelectorOfTheIssueExample() {
        val rule = parseSingleRule(
            exactRule("noMethods().that().areStatic().and().haveNameMatching(\"set.*\").should().bePublic()", "noMethods"),
        ) as MemberConventionRule

        assertEquals(
            MemberPredicateExpr.And(
                MemberPredicateExpr.HaveModifier("static", required = true),
                MemberPredicateExpr.HaveNameMatching("set.*", required = true),
            ),
            rule.predicate,
        )
        assertEquals(MemberConditionExpr.HaveModifier("public", required = true), rule.condition)
    }

    fun testParsesRepeatedDeclaringClassPredicatesMixedWithMemberPredicatesLeftToRight() {
        addMemberConventionStubs()
        val rule = parseSingleRule(
            exactRule(
                "noMethods().that().areDeclaredInClassesThat().resideInAPackage(\"..util..\")" +
                    ".or().areDeclaredInClassesThat().areInterfaces()" +
                    ".and().areAnnotatedWith(com.example.RequestMapping.class)" +
                    ".or().haveNameNotMatching(\"get.*\").should().bePublic()",
                "noMethods",
            ),
        ) as MemberConventionRule

        assertEquals(
            MemberPredicateExpr.Or(
                MemberPredicateExpr.And(
                    MemberPredicateExpr.Or(
                        MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..util.."), packageList = false)),
                        MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreInterfaces(expected = true)),
                    ),
                    MemberPredicateExpr.IsAnnotatedWith("com.example.RequestMapping", metaAnnotated = false),
                ),
                MemberPredicateExpr.HaveNameMatching("get.*", required = false),
            ),
            rule.predicate,
        )
    }

    fun testParsesMemberSelectorsOnConstructorSubjects() {
        addMemberConventionStubs()
        addSignatureCodeAccessTypeStubs()
        val rule = parseSingleRule(
            exactRule(
                "constructors().that().arePublic().and().haveRawParameterTypes(java.lang.String.class, int[].class)" +
                    ".and().areNotDeclaredIn(com.example.ResponseEntity.class).should().bePrivate()",
                "constructors",
            ),
        ) as MemberConventionRule

        assertEquals(MemberSubjectKind.Constructors, rule.subject)
        assertEquals(
            MemberPredicateExpr.And(
                MemberPredicateExpr.And(
                    MemberPredicateExpr.HaveModifier("public", required = true),
                    MemberPredicateExpr.HaveRawParameterTypes(listOf("java.lang.String", "int[]"), required = true),
                ),
                MemberPredicateExpr.DeclaredIn("com.example.ResponseEntity", required = false),
            ),
            rule.predicate,
        )
    }

    fun testParsesEveryNewMemberSelector() {
        addMemberConventionStubs()
        val cases = listOf(
            "noFields" to "areNotAnnotatedWith(com.example.RequestMapping.class)" to
                MemberPredicateExpr.IsAnnotatedWith("com.example.RequestMapping", metaAnnotated = false, required = false),
            "noFields" to "areNotMetaAnnotatedWith(com.example.RequestMapping.class)" to
                MemberPredicateExpr.IsAnnotatedWith("com.example.RequestMapping", metaAnnotated = true, required = false),
            "noFields" to "areNotPackagePrivate()" to MemberPredicateExpr.HaveModifier("package-private", required = false),
            "noFields" to "areFinal()" to MemberPredicateExpr.HaveModifier("final", required = true),
            "noMethods" to "areNotStatic()" to MemberPredicateExpr.HaveModifier("static", required = false),
            "noMethods" to "haveName(\"id\")" to MemberPredicateExpr.HaveName("id", required = true),
            "noMethods" to "doNotHaveName(\"id\")" to MemberPredicateExpr.HaveName("id", required = false),
            "noMethods" to "haveNameStartingWith(\"get\")" to MemberPredicateExpr.HaveNameStartingWith("get", required = true),
            "noMethods" to "haveNameNotStartingWith(\"get\")" to MemberPredicateExpr.HaveNameStartingWith("get", required = false),
            "noMethods" to "haveNameContaining(\"et\")" to MemberPredicateExpr.HaveNameContaining("et", required = true),
            "noMethods" to "haveNameNotContaining(\"et\")" to MemberPredicateExpr.HaveNameContaining("et", required = false),
            "noMethods" to "haveNameEndingWith(\"Id\")" to MemberPredicateExpr.HaveNameEndingWith("Id", required = true),
            "noMethods" to "haveNameNotEndingWith(\"Id\")" to MemberPredicateExpr.HaveNameEndingWith("Id", required = false),
            "noMethods" to "haveRawReturnType(com.example.ResponseEntity.class)" to
                MemberPredicateExpr.HaveRawReturnType("com.example.ResponseEntity", required = true),
            "noMethods" to "doNotHaveRawReturnType(\"com.example.ResponseEntity\")" to
                MemberPredicateExpr.HaveRawReturnType("com.example.ResponseEntity", required = false),
            "noMethods" to "haveRawParameterTypes(int.class)" to MemberPredicateExpr.HaveRawParameterTypes(listOf("int"), required = true),
            "noMethods" to "doNotHaveRawParameterTypes(long.class)" to MemberPredicateExpr.HaveRawParameterTypes(listOf("long"), required = false),
            "noFields" to "haveRawType(com.example.ResponseEntity.class)" to
                MemberPredicateExpr.HaveRawType("com.example.ResponseEntity", required = true),
            "noFields" to "doNotHaveRawType(com.example.ResponseEntity.class)" to
                MemberPredicateExpr.HaveRawType("com.example.ResponseEntity", required = false),
            "noFields" to "areDeclaredIn(com.example.ResponseEntity.class)" to
                MemberPredicateExpr.DeclaredIn("com.example.ResponseEntity", required = true),
        )
        val failures = cases.mapNotNull { (entryAndCall, expected) ->
            val (entryPoint, call) = entryAndCall
            val discovery = discoverSingleRule(exactRule("$entryPoint().that().$call.should().bePublic()", entryPoint))
            val predicate = (discovery.liveRule as? MemberConventionRule)?.predicate
            "$entryPoint $call: expected $expected but was $predicate (${discovery.descriptor.supportStatus})".takeIf { predicate != expected }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    fun testMemberSelectorWithAnUnresolvedTypeArgumentIsMetadataOnly() {
        val cases = listOf(
            "noMethods" to "haveRawReturnType(com.example.Missing.class)" to "haveRawReturnType",
            "noMethods" to "doNotHaveRawReturnType(com.example.Missing.class)" to "doNotHaveRawReturnType",
            "noFields" to "haveRawType(com.example.Missing.class)" to "haveRawType",
            "noFields" to "areDeclaredIn(com.example.Missing.class)" to "areDeclaredIn",
            "noMethods" to "areNotAnnotatedWith(com.example.Missing.class)" to "areNotAnnotatedWith",
        )
        val failures = cases.mapNotNull { (entryAndCall, methodName) ->
            val (entryPoint, call) = entryAndCall
            val discovery = discoverSingleRule(exactRule("$entryPoint().that().$call.should().bePublic()", entryPoint))
            val expected = SupportStatus.Unsupported(UnsupportedReason.UnresolvedSymbol(methodName, "com.example.Missing"))
            "$entryPoint $call: ${discovery.descriptor.supportStatus}".takeIf {
                discovery.liveRule != null || discovery.descriptor.supportStatus != expected
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    fun testMemberSelectorKeepsStringParameterTypesAndPrimitiveTypeArgumentsMetadataOnly() {
        val cases = listOf(
            "noMethods().that().haveRawParameterTypes(\"java.lang.String\").should().bePublic()",
            "noMethods().that().haveRawParameterTypes(com.example.Missing.class).should().bePublic()",
            // A type argument must name a class on the class path, as for the haveRawReturnType condition.
            "noMethods().that().haveRawReturnType(void.class).should().bePublic()",
            "noFields().that().haveRawType(int.class).should().bePublic()",
        )
        val failures = cases.mapNotNull { initializer ->
            val discovery = discoverSingleRule(exactRule(initializer, initializer.substringBefore("(")))
            "$initializer: ${discovery.descriptor.supportStatus}".takeIf { discovery.liveRule != null }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    fun testDeclaringClassImplementOfAClassIsNotAnInterface() {
        myFixture.addFileToProject("src/test/java/com/example/BaseModel.java", "package com.example; public class BaseModel {}")
        val discovery = discoverSingleRule(
            exactRule("noMethods().that().areDeclaredInClassesThat().implement(com.example.BaseModel.class).should().bePublic()", "noMethods"),
        )

        assertNull(discovery.liveRule)
        assertEquals(
            SupportStatus.Unsupported(UnsupportedReason.UnsupportedArgument("implement", 0, "com.example.BaseModel is not an interface")),
            discovery.descriptor.supportStatus,
        )
    }

    fun testParsesHaveNameNotMatchingAsANegatedMemberCondition() {
        val rule = parseSingleRule(exactRule("noMethods().should().haveNameNotMatching(\"^set.*\")", "noMethods")) as MemberConventionRule

        assertEquals(MemberConditionExpr.HaveNameMatching("^set.*", required = false), rule.condition)
    }

    fun testNotHaveNameMatchingIsNotAMemberCondition() {
        val matching = parseSingleRule(exactRule("noMethods().should().haveNameMatching(\"^set.*\")", "noMethods")) as MemberConventionRule
        assertEquals(MemberConditionExpr.HaveNameMatching("^set.*", required = true), matching.condition)

        val discovery = discoverSingleRule(exactRule("noMethods().should().notHaveNameMatching(\"^set.*\")", "noMethods"))
        assertNull(discovery.liveRule)
        assertEquals(
            SupportStatus.Unsupported(
                UnsupportedReason.UnsupportedCall("notHaveNameMatching", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            discovery.descriptor.supportStatus,
        )
    }

    private class LivePackagePatternCase(
        val shape: String,
        val code: String,
        val retainedPatterns: (LiveArchRule?) -> List<String>?,
    )

    private fun invalidPackageIdentifier(
        methodName: String,
        position: Int,
        identifier: String,
    ): UnsupportedReason = UnsupportedReason.UnsupportedArgument(
        methodName,
        position,
        "invalid package identifier '$identifier': ${PackagePattern.invalidReason(identifier)}",
    )

    private fun exactRule(
        initializer: String,
        entryPoint: String,
    ): String = """
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;
        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.$entryPoint;
        class ArchitectureRules {
            @ArchTest static final ArchRule rule = $initializer;
        }
    """.trimIndent()

    private fun classConventionRule(
        predicate: String,
        condition: String,
    ): String = """
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;
        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
        class ArchitectureRules {
            @ArchTest static final ArchRule rule = classes().that().$predicate.should().$condition;
        }
    """.trimIndent()

    private fun parseSingleRule(code: String): LiveArchRule {
        val source = findSingleSource(code)
        val discovery = ArchRuleParser.discover(source)
        return discovery?.liveRule ?: error("Expected supported ArchUnit Lens rule: ${discovery?.descriptor}")
    }

    private fun addSignatureCodeAccessTypeStubs() {
        myFixture.addFileToProject(
            "src/test/java/java/lang/String.java",
            "package java.lang; public final class String {}",
        )
        myFixture.addFileToProject(
            "src/test/java/java/lang/Object.java",
            "package java.lang; public class Object {}",
        )
    }

    private fun discoverSingleRule(code: String): DiscoveredArchRule {
        val source = findSingleSource(code)
        return ArchRuleParser.discover(source) ?: error("Expected discovered ArchUnit Lens rule")
    }

    private fun findSingleSource(code: String): ArchRuleSource {
        val file = configureJava(code)
        val sources = ArchRuleSourceFinder.findInFile(file)
        assertEquals(1, sources.size)
        return sources.single() as ArchRuleSource
    }

    private fun configureJava(code: String): PsiFile = myFixture.configureByText("ArchitectureRules.java", code)

    private fun addMemberConventionStubs() {
        myFixture.addFileToProject(
            "src/test/java/com/example/RequestMapping.java",
            "package com.example; public @interface RequestMapping {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/RestController.java",
            "package com.example; public @interface RestController {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ResponseEntity.java",
            "package com.example; public class ResponseEntity<T> {}",
        )
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
