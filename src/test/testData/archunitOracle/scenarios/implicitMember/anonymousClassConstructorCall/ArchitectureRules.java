import com.example.access.Holder;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Thread_constructor = noClasses().should().callConstructor(Thread.class);

    @ArchTest
    static final ArchRule no_Thread_String_constructor = noClasses().should().callConstructor(Thread.class, String.class);

    @ArchTest
    static final ArchRule no_Inner_constructor = noClasses().should().callConstructor(Holder.Inner.class, Holder.class, int.class);

    @ArchTest
    static final ArchRule anonymous_classes_must_not_call_Object_constructor = noClasses()
            .that().areAnonymousClasses()
            .should().callConstructor(Object.class);
}
