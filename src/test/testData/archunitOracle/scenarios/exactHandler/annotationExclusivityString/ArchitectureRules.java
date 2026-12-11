import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ArchitectureRules {
    @ArchTest
    static final ArchRule Entity_must_not_be_Transient = classes()
            .that().areAnnotatedWith("com.example.annotations.Entity")
            .should().notBeAnnotatedWith("com.example.annotations.Transient");
}
