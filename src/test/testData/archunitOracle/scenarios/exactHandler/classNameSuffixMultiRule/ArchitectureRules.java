import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule billing_classes_end_with_Service = classes()
            .that().resideInAPackage("..billing..")
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest
    static final ArchRule billing_classes_end_with_BillingService = classes()
            .that().resideInAPackage("..billing..")
            .should().haveSimpleNameEndingWith("BillingService");
}
