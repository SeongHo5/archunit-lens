import com.example.access.Api;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Api_defaultMethod = noClasses().should().callMethod(Api.class, "defaultMethod");

    @ArchTest
    static final ArchRule no_Api_staticMethod = noClasses().should().callMethod(Api.class, "staticMethod");

    @ArchTest
    static final ArchRule no_Api_abstractMethod = noClasses().should().callMethod(Api.class, "abstractMethod");

    @ArchTest
    static final ArchRule no_Api_helper = noClasses().should().callMethod(Api.class, "helper");
}
