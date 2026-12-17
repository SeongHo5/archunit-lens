import com.example.util.Util;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Util_counter_and_reset = noClasses()
            .should().accessField(Util.class, "counter")
            .andShould().callMethod(Util.class, "reset");
}
