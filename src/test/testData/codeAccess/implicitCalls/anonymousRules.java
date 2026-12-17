package com.example;

import com.example.lib.Base;
import com.example.lib.Task;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_Thread_constructor = noClasses().should().callConstructor(Thread.class);
    @ArchTest static final ArchRule no_Thread_String_constructor = noClasses().should().callConstructor(Thread.class, String.class);
    @ArchTest static final ArchRule no_Base_constructor = noClasses().should().callConstructor(Base.class);
    @ArchTest static final ArchRule no_Task_constructor = noClasses().should().callConstructor(Task.class, int.class);
    @ArchTest static final ArchRule no_Inner_constructor = noClasses().should()
            .callConstructor(com.example.app.Anonymous.Inner.class, com.example.app.Anonymous.class, int.class);
    @ArchTest static final ArchRule anonymous_must_not_call_Object_constructor = noClasses().that().areAnonymousClasses()
            .should().callConstructor(Object.class);
}
