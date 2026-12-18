import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// The accesses of each construct are its own: a nested, inner, local, or anonymous class, a record, an enum constant
// body, an interface with a default method, and a class that a sealed interface permits. A call on a value of a type
// variable accesses the erasure of the variable.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_access_infra = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().resideInAPackage("..infra..");
}
