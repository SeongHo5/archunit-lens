import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Object_toString = noClasses().should().callMethod(Object.class, "toString");
    @ArchTest
    static final ArchRule no_Runnable_toString = noClasses().should().callMethod(Runnable.class, "toString");
}
