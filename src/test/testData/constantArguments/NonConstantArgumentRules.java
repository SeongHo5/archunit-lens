package com.example.rules;

import com.example.shared.Layers;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Arguments whose value is not a compile-time constant keep their rule metadata-only. */
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class NonConstantArgumentRules {
    private static final String ENTITY = "Entity";
    private static final String DESCRIPTION = "Entities are named";
    private static final String INVALID_PACKAGE = "..domain...";
    private static String mutableSuffix = "Entity";
    private static final String computedSuffix = String.valueOf("Entity");
    private static final String NULL_SUFFIX = null;

    static String suffix() {
        return "Entity";
    }

    @ArchTest static final ArchRule non_final_field = classes().that().resideInAPackage("..domain..")
            .should().haveSimpleNameEndingWith(mutableSuffix);
    @ArchTest static final ArchRule final_field_with_call_initializer = classes().that().resideInAPackage("..domain..")
            .should().haveSimpleNameEndingWith(computedSuffix);
    @ArchTest static final ArchRule null_constant = classes().that().resideInAPackage("..domain..")
            .should().haveSimpleNameEndingWith(NULL_SUFFIX);
    @ArchTest static final ArchRule method_call = classes().that().resideInAPackage("..domain..")
            .should().haveSimpleNameEndingWith(suffix());
    @ArchTest static final ArchRule concatenation_with_non_constant = classes().that().resideInAPackage("..domain..")
            .should().haveSimpleNameEndingWith(ENTITY + mutableSuffix);
    @ArchTest static final ArchRule second_argument_non_constant = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(Layers.WEB, mutableSuffix);
    @ArchTest static final ArchRule invalid_constant_package = classes().that().resideInAPackage(INVALID_PACKAGE)
            .should().haveSimpleNameEndingWith(ENTITY);
    @ArchTest static final ArchRule string_constant_owner = noClasses().should().callMethod(Layers.LOGGER_OWNER, "error");

    // `as(...)` reads only a literal description; `because(...)` folds a constant reason as before.
    @ArchTest static final ArchRule constant_description = classes().that().resideInAPackage("..domain..")
            .should().haveSimpleNameEndingWith(ENTITY).as(DESCRIPTION).because(DESCRIPTION);
}
