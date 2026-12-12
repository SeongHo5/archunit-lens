import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.stereotype.Service;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule services_do_not_end_with_Service =
            classes().that().areAnnotatedWith(Service.class)
                    .should().haveSimpleNameNotEndingWith("Service");

    @ArchTest
    static final ArchRule services_end_with_Service =
            classes().that().areAnnotatedWith(Service.class)
                    .should().haveSimpleNameEndingWith("Service");
}
