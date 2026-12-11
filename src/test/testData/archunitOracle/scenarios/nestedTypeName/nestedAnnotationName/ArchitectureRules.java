import com.example.shared.Outer;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ArchitectureRules {
    @ArchTest
    static final ArchRule handlers_selected_by_binary_name = classes()
            .that().areAnnotatedWith("com.example.shared.Outer$Nested")
            .should().haveSimpleNameEndingWith("Handler");
    @ArchTest
    static final ArchRule handlers_selected_by_canonical_name = classes()
            .that().areAnnotatedWith("com.example.shared.Outer.Nested")
            .should().haveSimpleNameEndingWith("Handler");
    @ArchTest
    static final ArchRule handlers_selected_by_class_literal = classes()
            .that().areAnnotatedWith(Outer.Nested.class)
            .should().haveSimpleNameEndingWith("Handler");
}
