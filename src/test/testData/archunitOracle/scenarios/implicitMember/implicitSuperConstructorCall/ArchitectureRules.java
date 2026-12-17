import com.example.access.Base;
import com.example.access.Outer;
import com.example.access.Parent;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Base_constructor = noClasses().should().callConstructor(Base.class);

    @ArchTest
    static final ArchRule no_Parent_constructor = noClasses().should().callConstructor(Parent.class);

    @ArchTest
    static final ArchRule no_Parent_String_constructor = noClasses().should().callConstructor(Parent.class, String.class);

    @ArchTest
    static final ArchRule no_Inner_constructor = noClasses().should().callConstructor(Outer.Inner.class, Outer.class);
}
