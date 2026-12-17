import com.example.annotations.Internal;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

/**
 * Two rules, one of each polarity, that forbid the same meta-annotation on the same methods. ArchUnit reports one
 * violation per rule for each such method.
 */
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule interface_methods_must_not_be_Internal = methods()
            .that().areDeclaredInClassesThat().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
    @ArchTest
    static final ArchRule no_interface_method_is_Internal = noMethods()
            .that().areDeclaredInClassesThat().areInterfaces()
            .should().beMetaAnnotatedWith(Internal.class);
}
