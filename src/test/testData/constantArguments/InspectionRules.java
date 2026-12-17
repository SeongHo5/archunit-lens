package com.example.architecture;

import com.example.shared.Layers;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class InspectionRules {
    private static final String BASE = "com.example";
    private static String mutableWeb = "..web..";

    @ArchTest static final ArchRule web_suffix = classes().that().resideInAPackage(Layers.WEB)
            .should().haveSimpleNameEndingWith(Layers.CONTROLLER_SUFFIX);

    @ArchTest static final ArchRule domain_independent_of_web = noClasses().that().resideInAPackage(BASE + ".domain..")
            .should().dependOnClassesThat().resideInAPackage(BASE + ".web..");

    @ArchTest static final ArchRule dynamic_web_suffix = classes().that().resideInAPackage(mutableWeb)
            .should().haveSimpleNameEndingWith(Layers.CONTROLLER_SUFFIX);
}
