import com.example.infrastructure.InfraLog;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_InfraLog_enabled = noClasses().should().callMethod(InfraLog.class, "enabled");
    @ArchTest
    static final ArchRule no_InfraLog_level = noClasses().should().accessField(InfraLog.class, "level");
    @ArchTest
    static final ArchRule no_InfraLog_constructor = noClasses().should().callConstructor(InfraLog.class);
}
