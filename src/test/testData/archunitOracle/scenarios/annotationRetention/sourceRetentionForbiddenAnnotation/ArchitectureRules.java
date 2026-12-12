import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    // ArchUnit rejects the class literal of a SOURCE-retained annotation when the rule is created,
    // so the rule has to name the annotation.
    @ArchTest
    static final ArchRule domain_must_not_be_SourceOnly = classes()
            .that().resideInAPackage("..domain..")
            .should().notBeAnnotatedWith("com.example.annotations.SourceOnly");
}
