package com.example;

import com.example.lib.Base;
import com.example.lib.Guarded;
import com.example.lib.Hidden;
import com.example.lib.Parent;
import com.example.lib.Varargs;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_Base_constructor = noClasses().should().callConstructor(Base.class);
    @ArchTest static final ArchRule no_Base_constructor_again = noClasses().should().callConstructor(Base.class);
    @ArchTest static final ArchRule no_Parent_constructor = noClasses().should().callConstructor(Parent.class);
    @ArchTest static final ArchRule no_Parent_String_constructor = noClasses().should().callConstructor(Parent.class, String.class);
    @ArchTest static final ArchRule no_Inner_constructor = noClasses().should().callConstructor(com.example.app.ImplicitSuper.Shell.Inner.class, com.example.app.ImplicitSuper.Shell.class);
    @ArchTest static final ArchRule no_Guarded_constructor = noClasses().should().callConstructor(Guarded.class);
    @ArchTest static final ArchRule no_Hidden_constructor = noClasses().should().callConstructor(Hidden.class);
    @ArchTest static final ArchRule no_Varargs_constructor = noClasses().should().callConstructor(Varargs.class, String[].class);
    @ArchTest static final ArchRule no_Object_constructor = noClasses().that().resideInAPackage("..objects..")
            .should().callConstructor(Object.class);
    @ArchTest static final ArchRule no_Enum_constructor = noClasses().should().callConstructor(Enum.class, String.class, int.class);
    @ArchTest static final ArchRule no_Record_constructor = noClasses().should().callConstructor(Record.class);
    @ArchTest static final ArchRule domain_must_not_construct_Base = noClasses().that().resideInAPackage("..domain..")
            .should().callConstructor(Base.class);
}
