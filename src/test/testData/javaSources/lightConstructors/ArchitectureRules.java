package com.example.rules;
import com.example.lib.*;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule access = noClasses().should().accessClassesThat().resideInAPackage("..lib..");
    @ArchTest static final ArchRule base = noClasses().should().callConstructor(Base.class);
    @ArchTest static final ArchRule overloaded = noClasses().should().callConstructor(Overloaded.class);
    @ArchTest static final ArchRule accessEnum = noClasses().should().accessClassesThat().haveSimpleName("Enum");
}
