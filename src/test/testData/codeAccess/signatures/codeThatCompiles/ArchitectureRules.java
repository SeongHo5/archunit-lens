package com.example;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule declared_constructors = noClasses().should()
            .callConstructor(org.example.Target.class, java.lang.String.class)
            .orShould().callConstructor(org.example.HiddenTarget.class, java.lang.String.class)
            .orShould().callConstructor(org.example.AbstractTarget.class)
            .orShould().callConstructor(org.example.Base.class, java.lang.String.class)
            .orShould().callConstructor(com.example.Chained.class, java.lang.String.class)
            .orShould().callConstructor(org.example.Guarded.class, java.lang.String.class)
            .orShould().callConstructor(com.example.Nest.class, java.lang.String.class);
    @ArchTest static final ArchRule methods = noClasses().should()
            .callMethod(org.example.Target.class, "call", java.lang.String.class)
            .orShould().callMethod(org.example.Target.class, "hidden")
            .orShould().callMethod(org.example.Target.class, "instanceMethod")
            .orShould().callMethod(com.example.Sub.class, "guardedMethod")
            .orShould().callMethod(org.example.Visible.class, "shared");
    @ArchTest static final ArchRule fields = noClasses().should()
            .accessField(org.example.Target.class, "open")
            .orShould().accessField(org.example.Target.class, "secret")
            .orShould().accessField(org.example.Target.class, "instanceField")
            .orShould().accessField(com.example.Sub.class, "guardedField")
            .orShould().accessField(org.example.Visible.class, "sharedField");
}
