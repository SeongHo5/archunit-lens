package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ConstructorRules {
    @ArchTest static final ArchRule a = constructors().that().areDeclaredInClassesThat().areAssignableTo("com.example.targets.T1").should().bePrivate();
}
