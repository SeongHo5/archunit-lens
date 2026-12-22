package io.github.archunitlens.inspections

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting

/**
 * The suffix, annotation exclusivity, interface naming, and class meta-annotation rules also evaluate anonymous classes
 * and the `package-info` class of an annotated package. ArchUnit gives an anonymous class the simple name `""`, and
 * Lens knows only the name, package, and class kind of `package-info`, so these rules warn there only through the
 * suffix, as ArchUnit does. The suffix rule is the control that the classes are evaluated at all.
 */
class ClassConventionImplicitClassInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        listOf("Primary", "Secondary", "Internal", "Plain").forEach { name ->
            myFixture.addFileToProject("com/example/annotations/$name.java", "package com.example.annotations; public @interface $name {}")
        }
        myFixture.addFileToProject(
            "com/example/annotations/Composed.java",
            "package com.example.annotations; @Internal public @interface Composed {}",
        )
        myFixture.addFileToProject("com/example/converted/BaseMapper.java", "package com.example.converted; public interface BaseMapper {}")
        myFixture.addFileToProject(
            "com/example/ArchitectureRules.java",
            """
                package com.example;

                import com.example.annotations.Internal;
                import com.example.annotations.Primary;
                import com.example.annotations.Secondary;
                import com.example.converted.BaseMapper;
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;

                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = "")
                class ArchitectureRules {
                    @ArchTest static final ArchRule converted_end_with_Mapper = classes()
                            .that().resideInAPackage("..converted..")
                            .should().haveSimpleNameEndingWith("Mapper");
                    @ArchTest static final ArchRule primary_is_not_secondary = classes()
                            .that().areAnnotatedWith(Primary.class)
                            .should().notBeAnnotatedWith(Secondary.class);
                    @ArchTest static final ArchRule mappers_are_base_mapper_interfaces = classes()
                            .that().haveSimpleNameEndingWith("Mapper")
                            .should().beInterfaces().andShould().beAssignableTo(BaseMapper.class);
                    @ArchTest static final ArchRule interfaces_are_not_internal = classes()
                            .that().areInterfaces()
                            .should().notBeMetaAnnotatedWith(Internal.class);
                }
            """.trimIndent(),
        )
    }

    fun testAnAnonymousClassIsNotSelectedByTheSimpleNameOfItsBaseType() {
        myFixture.addFileToProject(
            "com/example/converted/Factory.java",
            """
                package com.example.converted;

                public class Factory {
                    final BaseMapper anonymous = new BaseMapper() {
                    };

                    static class LegacyMapper {
                    }
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                "BaseMapper" to "converted_end_with_Mapper",
                "Factory" to "converted_end_with_Mapper",
                "LegacyMapper" to "mappers_are_base_mapper_interfaces",
                "LegacyMapper" to "mappers_are_base_mapper_interfaces",
            ),
            warnings("com/example/converted/Factory.java"),
        )
    }

    fun testPackageInfoWarnsOnlyThroughItsSimpleName() {
        myFixture.addFileToProject(
            "com/example/converted/package-info.java",
            """
                @com.example.annotations.Primary
                @com.example.annotations.Plain
                package com.example.converted;
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "com/example/converted/AuditMapper.java",
            "package com.example.converted; @com.example.annotations.Composed public interface AuditMapper extends BaseMapper {}",
        )
        myFixture.addFileToProject(
            "com/example/converted/DualMapper.java",
            "package com.example.converted; @com.example.annotations.Primary @com.example.annotations.Secondary public interface DualMapper extends BaseMapper {}",
        )

        assertEquals(listOf("com.example.converted" to "converted_end_with_Mapper"), warnings("com/example/converted/package-info.java"))
        assertEquals(listOf("@com.example.annotations.Composed" to "interfaces_are_not_internal"), warnings("com/example/converted/AuditMapper.java"))
        assertEquals(listOf("@com.example.annotations.Secondary" to "primary_is_not_secondary"), warnings("com/example/converted/DualMapper.java"))
    }

    private fun warnings(path: String): List<Pair<String, String>> {
        myFixture.configureFromTempProjectFile(path)
        return myFixture.checkedHighlighting()
            .archUnitLensWarningsByRule()
            .map { (rule, warning) -> myFixture.file.text.substring(warning.startOffset, warning.endOffset) to rule }
            .sortedWith(compareBy({ it.first }, { it.second }))
    }
}
