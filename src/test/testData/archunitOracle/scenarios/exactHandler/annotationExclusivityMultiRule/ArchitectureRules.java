import com.example.annotations.Entity;
import com.example.annotations.Aggregate;
import com.example.annotations.Transient;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule Entity_must_not_be_Transient = classes()
            .that().areAnnotatedWith(Entity.class)
            .should().notBeAnnotatedWith(Transient.class);
    @ArchTest
    static final ArchRule Aggregate_must_not_be_Transient = classes()
            .that().areAnnotatedWith(Aggregate.class)
            .should().notBeAnnotatedWith(Transient.class);
}
