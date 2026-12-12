import com.example.annotations.Internal;
import com.example.annotations.Experimental;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule interface_methods_must_not_be_Internal = methods()
            .that().areDeclaredInClassesThat().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
    @ArchTest
    static final ArchRule interface_methods_must_not_be_Experimental = methods()
            .that().areDeclaredInClassesThat().areInterfaces()
            .should().notBeMetaAnnotatedWith(Experimental.class);
}
