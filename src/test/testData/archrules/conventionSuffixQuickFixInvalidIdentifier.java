import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.stereotype.Service;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule services_end_with_dash_Impl =
            classes().that().areAnnotatedWith(Service.class)
                    .should().haveSimpleNameEndingWith("-Impl");

    @ArchTest
    static final ArchRule services_end_with_Impl =
            classes().that().areAnnotatedWith(Service.class)
                    .should().haveSimpleNameEndingWith("Impl");
}
