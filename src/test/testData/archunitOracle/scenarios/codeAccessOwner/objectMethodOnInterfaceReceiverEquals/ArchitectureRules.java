import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Object_equals = noClasses().should().callMethod(Object.class, "equals", Object.class);
    @ArchTest
    static final ArchRule no_CharSequence_equals = noClasses().should().callMethod(CharSequence.class, "equals", Object.class);
}
