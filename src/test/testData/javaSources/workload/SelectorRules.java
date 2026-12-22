package com.example.rules;
import com.example.infra.Marker;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class SelectorRules {
    @ArchTest static final ArchRule names = classes().that().haveSimpleNameEndingWith("Service").should()
            .onlyDependOnClassesThat().haveSimpleNameNotStartingWith("Dep");
    @ArchTest static final ArchRule annotations = noClasses().that().areAnnotatedWith(Marker.class).should()
            .dependOnClassesThat().haveSimpleNameStartingWith("Dep");
}
