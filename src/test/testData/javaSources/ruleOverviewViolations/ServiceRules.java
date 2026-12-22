package com.example.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "com.example.app")
public class ServiceRules {
    @ArchTest
    static final ArchRule services_end_with_service =
            classes().that().resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule helper_one = classes().should().notBeMetaAnnotatedWith(proxyAnnotations());
}
