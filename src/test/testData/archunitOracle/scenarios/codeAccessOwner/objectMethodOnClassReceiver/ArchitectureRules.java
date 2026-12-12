import com.example.access.Plain;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Object_hashCode = noClasses().should().callMethod(Object.class, "hashCode");
    @ArchTest
    static final ArchRule no_Plain_hashCode = noClasses().should().callMethod(Plain.class, "hashCode");
}
