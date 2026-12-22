package org.example;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule implicit_default_constructors = noClasses().should()
            .callConstructor(org.example.ImplicitTarget.class)
            .orShould().callConstructor(org.example.AbstractImplicit.class)
            .orShould().callConstructor(org.example.ExplicitTarget.class)
            .orShould().callConstructor(org.example.PackageTarget.class);
}
