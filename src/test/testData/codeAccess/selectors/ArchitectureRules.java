import com.example.acc.Aggregate;
import com.example.acc.Base;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule domain_must_not_call_sm = noClasses().that().resideInAPackage("..domain..")
            .should().callMethod(Base.class, "sm");
    @ArchTest static final ArchRule domain_must_not_construct_base = noClasses().that().resideInAPackage("..domain..")
            .should().callConstructor(Base.class, int.class);
    @ArchTest static final ArchRule domain_unsupported_selector_must_not_construct_base = noClasses().that().resideInAPackage("..domain..")
            .and().belongToAnyOf(Base.class)
            .should().callConstructor(Base.class, int.class);
    @ArchTest static final ArchRule aggregates_must_not_call_sm = noClasses().that().areAnnotatedWith(Aggregate.class)
            .should().callMethod(Base.class, "sm");
    @ArchTest static final ArchRule aggregates_must_not_read_counter_and_construct_base = noClasses().that().areAnnotatedWith(Aggregate.class)
            .should().accessField(Base.class, "counter").andShould().callConstructor(Base.class);
    @ArchTest static final ArchRule first_local_workers_must_not_call_sm = noClasses().that().haveNameMatching(".*\\$1LocalWorker")
            .should().callMethod(Base.class, "sm");
    @ArchTest static final ArchRule workers_must_not_call_sm = noClasses().that().haveNameMatching(".*Worker")
            .should().callMethod(Base.class, "sm");
}
