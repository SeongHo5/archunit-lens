import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// ArchUnit 1.4.1 reads no catch clause; ArchUnit 1.5.0 and later read the type of each clause whose try-catch block they
// import (#142). archunit-version-dependent.txt pins the verdicts of both versions.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_must_not_depend_on_infrastructure = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
}
