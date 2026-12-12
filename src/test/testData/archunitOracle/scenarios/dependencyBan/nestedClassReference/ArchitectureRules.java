import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule selfcontained_must_not_depend_on_selfcontained = noClasses()
            .that().resideInAPackage("..selfcontained..")
            .should().dependOnClassesThat().resideInAPackage("..selfcontained..");
}
