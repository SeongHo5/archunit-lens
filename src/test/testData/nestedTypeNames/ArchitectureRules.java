package com.example;

import com.example.shared.Outer;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule selected_by_binary_name = classes()
            .that().areAnnotatedWith("com.example.shared.Outer$Nested")
            .should().haveSimpleNameEndingWith("Zzz");
    @ArchTest static final ArchRule selected_by_canonical_name = classes()
            .that().areAnnotatedWith("com.example.shared.Outer.Nested")
            .should().haveSimpleNameEndingWith("Zzz");
    @ArchTest static final ArchRule selected_by_class_literal = classes()
            .that().areAnnotatedWith(Outer.Nested.class)
            .should().haveSimpleNameEndingWith("Zzz");

    @ArchTest static final ArchRule meta_selected_by_binary_name = classes()
            .that().areMetaAnnotatedWith("com.example.shared.Outer$Meta")
            .should().haveSimpleNameEndingWith("Zzz");
    @ArchTest static final ArchRule meta_selected_by_canonical_name = classes()
            .that().areMetaAnnotatedWith("com.example.shared.Outer.Meta")
            .should().haveSimpleNameEndingWith("Zzz");

    @ArchTest static final ArchRule tagged_needs_binary_name = classes()
            .that().haveSimpleNameEndingWith("Tagged")
            .should().beAnnotatedWith("com.example.shared.Outer$Nested");
    @ArchTest static final ArchRule tagged_needs_canonical_name = classes()
            .that().haveSimpleNameEndingWith("Tagged")
            .should().beAnnotatedWith("com.example.shared.Outer.Nested");

    @ArchTest static final ArchRule adapters_assignable_by_binary_name = classes()
            .that().haveSimpleNameEndingWith("Adapter")
            .should().beAssignableTo("com.example.shared.Outer$Port");
    @ArchTest static final ArchRule adapters_assignable_by_canonical_name = classes()
            .that().haveSimpleNameEndingWith("Adapter")
            .should().beAssignableTo("com.example.shared.Outer.Port");
    @ArchTest static final ArchRule port_methods_are_static = methods()
            .that().areDeclaredInClassesThat().implement("com.example.shared.Outer$Port")
            .should().beStatic();
    @ArchTest static final ArchRule port_methods_by_canonical_name = methods()
            .that().areDeclaredInClassesThat().implement("com.example.shared.Outer.Port")
            .should().beStatic();
    @ArchTest static final ArchRule gateways_assignable_by_binary_name = classes()
            .that().haveSimpleNameEndingWith("Gateway")
            .should().beInterfaces()
            .andShould().beAssignableTo("com.example.shared.Outer$Port");
    @ArchTest static final ArchRule gateways_assignable_by_canonical_name = classes()
            .that().haveSimpleNameEndingWith("Gateway")
            .should().beInterfaces()
            .andShould().beAssignableTo("com.example.shared.Outer.Port");

    @ArchTest static final ArchRule tagged_methods_are_static = methods()
            .that().areAnnotatedWith("com.example.shared.Outer$Nested")
            .should().beStatic();
    @ArchTest static final ArchRule tagged_methods_return_helper = methods()
            .that().areAnnotatedWith(Outer.Nested.class)
            .should().haveRawReturnType("com.example.shared.Outer$Helper");
    @ArchTest static final ArchRule tagged_methods_return_helper_by_canonical_name = methods()
            .that().areAnnotatedWith(Outer.Nested.class)
            .should().haveRawReturnType("com.example.shared.Outer.Helper");

    @ArchTest static final ArchRule no_nested_helper_calls = noClasses().should()
            .callMethod(Outer.Helper.class, "help", Outer.Helper.class);

    @ArchTest static final ArchRule legacy_nested_exclusive = classes()
            .that().areAnnotatedWith("com.example.shared.Outer$Nested")
            .should().notBeAnnotatedWith(Deprecated.class);
}
