import com.example.acc.Aggregate;
import com.example.acc.Base;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule aggregates_must_not_call_sm = noClasses().that().areAnnotatedWith(Aggregate.class)
            .should().callMethod(Base.class, "sm");

    @ArchTest
    static final ArchRule aggregates_must_not_read_counter_and_construct_base = noClasses().that().areAnnotatedWith(Aggregate.class)
            .should().accessField(Base.class, "counter")
            .andShould().callConstructor(Base.class);
}
