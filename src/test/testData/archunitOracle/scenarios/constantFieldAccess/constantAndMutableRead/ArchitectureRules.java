import com.example.constants.Limits;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Limits_MAX = noClasses().should().accessField(Limits.class, "MAX");
    @ArchTest
    static final ArchRule no_Limits_current = noClasses().should().accessField(Limits.class, "current");
}
