import com.example.access.Util;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Util_run = noClasses().should().callMethod(Util.class, "run");

    @ArchTest
    static final ArchRule no_Util_work = noClasses().should().callMethod(Util.class, "work");

    @ArchTest
    static final ArchRule no_Nested_staticMethod = noClasses().should().callMethod(Util.Nested.class, "staticMethod");
}
