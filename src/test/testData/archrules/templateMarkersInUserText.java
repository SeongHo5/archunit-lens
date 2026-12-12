import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule services_end_with_service = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service")
            .because("see adr.md#references and #loc");

    @ArchTest
    static final ArchRule no_fields_match_marker_pattern = noFields()
            .should().haveNameMatching("value(#ref)?");
}
