import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Requires javac 22
// A record pattern calls the accessor of each component, also of one that the unnamed pattern _ matches.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_access_infra = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().resideInAPackage("..infra..");

    @ArchTest
    static final ArchRule app_must_not_access_outer = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().resideInAPackage("..outer..");
}
