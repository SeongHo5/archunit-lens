import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ArchitectureRules {
    // ArchUnit rejects the class literal of a SOURCE-retained annotation when the rule is created,
    // so the rule has to name the annotation.
    @ArchTest
    static final ArchRule SourceOnly_classes_end_with_Entity = classes()
            .that().areAnnotatedWith("com.example.annotations.SourceOnly")
            .should().haveSimpleNameEndingWith("Entity");
}
