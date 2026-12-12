import com.example.access.Base;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Base_instanceMethod = noClasses().should().callMethod(Base.class, "instanceMethod");

    @ArchTest
    static final ArchRule no_Object_hashCode = noClasses().should().callMethod(Object.class, "hashCode");
}
