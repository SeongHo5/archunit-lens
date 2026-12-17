import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;

// Pins ArchUnit's rule description of a rule without that(), for the subjects no other scenario uses so (#180).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule classes_start_with_W = classes()
            .should().haveSimpleNameStartingWith("W");

    @ArchTest
    static final ArchRule constructors_are_private = constructors()
            .should().bePrivate();
}
