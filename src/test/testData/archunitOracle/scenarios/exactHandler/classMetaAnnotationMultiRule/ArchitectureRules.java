import com.example.annotations.Internal;
import com.example.annotations.Experimental;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule interfaces_must_not_be_Internal = classes()
            .that().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
    @ArchTest
    static final ArchRule interfaces_must_not_be_Experimental = classes()
            .that().areInterfaces()
            .should().notBeMetaAnnotatedWith(Experimental.class);
}
