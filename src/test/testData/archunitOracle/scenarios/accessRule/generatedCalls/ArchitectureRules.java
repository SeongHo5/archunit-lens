import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// The calls that javac generates without a written owner are accesses: close() of a try-with-resources resource,
// iterator() of an enhanced for, and ordinal() of a switch on an enum, whose synthetic switch map class
// (SwitchesMode$1) calls values() and ordinal() and reads the constants as well.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_access_infra = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().resideInAPackage("..infra..");
}
