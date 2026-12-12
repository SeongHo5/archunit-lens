import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

// A class in the default package can be named only from the default package, so these sources have no package.
@AnalyzeClasses(packages = "")
class ArchitectureRules {
    @ArchTest
    static final ArchRule orders_must_not_be_DefaultMarker = classes()
            .that().haveSimpleNameEndingWith("Order")
            .should().notBeAnnotatedWith(DefaultMarker.class);
    @ArchTest
    static final ArchRule DefaultMarker_classes_are_orders = classes()
            .that().areAnnotatedWith(DefaultMarker.class)
            .should().haveSimpleNameEndingWith("Order");
    @ArchTest
    static final ArchRule orders_are_DefaultBase = classes()
            .that().haveSimpleNameEndingWith("Order")
            .should().beAssignableTo(DefaultBase.class);
    @ArchTest
    static final ArchRule no_method_is_DefaultMarker = noMethods()
            .should().beAnnotatedWith(DefaultMarker.class);
}
