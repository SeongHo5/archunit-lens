import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Requires javac 21
// A record pattern calls the accessor of each component on the record type, which is an access; the instanceof check
// of a type pattern is not.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_access_infra = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().resideInAPackage("..infra..");
}
