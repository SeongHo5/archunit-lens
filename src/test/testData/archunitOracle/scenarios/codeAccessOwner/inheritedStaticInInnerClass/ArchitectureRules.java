import com.example.access.Base;
import com.example.access.InheritedStaticInInnerClass;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Base_staticField = noClasses().should().accessField(Base.class, "staticField");
    @ArchTest
    static final ArchRule no_Base_staticMethod = noClasses().should().callMethod(Base.class, "staticMethod");
    @ArchTest
    static final ArchRule no_Outer_staticField = noClasses().should().accessField(InheritedStaticInInnerClass.class, "staticField");
    @ArchTest
    static final ArchRule no_Outer_staticMethod = noClasses().should().callMethod(InheritedStaticInInnerClass.class, "staticMethod");
}
