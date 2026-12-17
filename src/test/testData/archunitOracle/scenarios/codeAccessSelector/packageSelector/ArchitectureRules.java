import com.example.acc.Base;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_must_not_call_sm = noClasses().that().resideInAPackage("..domain..")
            .should().callMethod(Base.class, "sm");

    @ArchTest
    static final ArchRule domain_must_not_read_counter_and_construct_base = noClasses().that().resideInAPackage("..domain..")
            .should().accessField(Base.class, "counter")
            .andShould().callConstructor(Base.class);
}
