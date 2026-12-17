import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule legacy_names_start_with_Order = classes()
            .that().resideInAPackage("..legacy..")
            .should().haveSimpleNameStartingWith("Order");
}
