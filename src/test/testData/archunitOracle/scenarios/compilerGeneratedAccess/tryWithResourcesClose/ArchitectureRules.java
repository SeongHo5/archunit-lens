import com.example.access.Res;
import com.example.access.SubRes;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// try-with-resources calls close() on the static type of each resource.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Res_close = noClasses().should().callMethod(Res.class, "close");

    @ArchTest
    static final ArchRule no_SubRes_close = noClasses().should().callMethod(SubRes.class, "close");

    @ArchTest
    static final ArchRule no_AutoCloseable_close = noClasses().should().callMethod(AutoCloseable.class, "close");
}
