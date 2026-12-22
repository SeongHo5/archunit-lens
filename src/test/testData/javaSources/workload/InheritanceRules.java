package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class InheritanceRules {
    @ArchTest static final ArchRule a = classes().that().areAssignableTo("com.example.targets.T1").should().haveSimpleNameEndingWith("X");
    @ArchTest static final ArchRule b = classes().that().resideInAPackage("..work..").should().notBeAssignableTo("com.example.targets.T2");
    @ArchTest static final ArchRule c = classes().that().resideInAPackage("..work..").should().beAssignableFrom("com.example.targets.T3");
    @ArchTest static final ArchRule d = classes().that().resideInAPackage("..work..").should().implement("com.example.targets.T4");
}
