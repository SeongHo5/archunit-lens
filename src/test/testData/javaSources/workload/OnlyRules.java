package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class OnlyRules {
    @ArchTest static final ArchRule packages = classes().that().resideInAPackage("..app..").should()
            .onlyDependOnClassesThat().resideInAnyPackage("..app..", "java..");
    @ArchTest static final ArchRule names = classes().that().resideInAPackage("..app..").should()
            .onlyDependOnClassesThat().haveSimpleNameNotStartingWith("Dep");
}
