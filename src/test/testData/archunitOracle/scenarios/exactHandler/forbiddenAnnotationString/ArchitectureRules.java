import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "")
class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_must_not_be_Entity = noClasses()
            .that().resideInAPackage("..domain..")
            .should().beAnnotatedWith("com.example.annotations.Entity");

    @ArchTest
    static final ArchRule domain_must_not_be_Outer_Nested = noClasses()
            .that().resideInAPackage("..domain..")
            .should().beAnnotatedWith("com.example.annotations.Outer$Nested");
}
