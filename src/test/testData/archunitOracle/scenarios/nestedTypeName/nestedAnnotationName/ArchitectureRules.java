import com.example.shared.Outer;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule handlers_selected_by_binary_name = classes()
            .that().areAnnotatedWith("com.example.shared.Outer$Nested")
            .should().haveSimpleNameEndingWith("Handler");
    // A canonical nested name selects no class in ArchUnit, so it is checked as a condition instead.
    @ArchTest
    static final ArchRule tagged_annotated_with_canonical_name = classes()
            .that().haveSimpleNameEndingWith("Tagged")
            .should().beAnnotatedWith("com.example.shared.Outer.Nested");
    @ArchTest
    static final ArchRule handlers_selected_by_class_literal = classes()
            .that().areAnnotatedWith(Outer.Nested.class)
            .should().haveSimpleNameEndingWith("Handler");
}
