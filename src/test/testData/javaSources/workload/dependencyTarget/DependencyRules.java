package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class DependencyRules {
    @ArchTest static final ArchRule no_adapters = noClasses().that().resideInAPackage("..work..").should()
            .dependOnClassesThat().haveSimpleNameEndingWith("Adapter");
}
