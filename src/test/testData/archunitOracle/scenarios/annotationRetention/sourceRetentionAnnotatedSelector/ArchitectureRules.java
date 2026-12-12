import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    // ArchUnit rejects the class literal of a SOURCE-retained annotation when the rule is created,
    // so the rule has to name the annotation. The selector is negated so that the rule selects the
    // SOURCE-annotated class instead of selecting no class.
    @ArchTest
    static final ArchRule non_SourceOnly_classes_end_with_Entity = classes()
            .that().areNotAnnotatedWith("com.example.annotations.SourceOnly")
            .should().haveSimpleNameEndingWith("Entity");
}
