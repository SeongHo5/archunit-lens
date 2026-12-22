import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// ArchUnit counts the accesses of a class to its own members, but reads no dependency of a class on itself.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule services_must_not_access_services = noClasses().that().haveSimpleNameEndingWith("Service")
            .should().accessClassesThat().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule services_must_not_depend_on_services = noClasses().that().haveSimpleNameEndingWith("Service")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule anonymous_classes_must_not_access_anonymous_classes = noClasses().that().areAnonymousClasses()
            .should().accessClassesThat().areAnonymousClasses();
}
