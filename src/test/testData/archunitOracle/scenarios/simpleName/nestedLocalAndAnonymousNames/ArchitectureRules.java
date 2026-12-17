import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule names_start_with_Order = classes()
            .that().resideInAPackage("..names..")
            .should().haveSimpleNameStartingWith("Order");

    @ArchTest
    static final ArchRule names_do_not_contain_Service = classes()
            .that().resideInAPackage("..names..")
            .should().haveSimpleNameNotContaining("Service");

    @ArchTest
    static final ArchRule service_names_do_not_start_with_Inner = classes()
            .that().haveSimpleNameContaining("Service")
            .should().haveSimpleNameNotStartingWith("Inner");

    @ArchTest
    static final ArchRule all_but_the_outer_class_are_not_Line = classes()
            .that().doNotHaveSimpleName("OrderService").and().resideInAPackage("..names..")
            .should().notHaveSimpleName("Line");

    @ArchTest
    static final ArchRule names_contain_o = classes()
            .that().haveSimpleNameStartingWith("")
            .should().haveSimpleNameContaining("o");

    @ArchTest
    static final ArchRule Mode_is_named_Mode = classes()
            .that().haveSimpleName("Mode")
            .should().haveSimpleName("Mode");

    @ArchTest
    static final ArchRule names_not_starting_with_Order_are_Port = classes()
            .that().haveSimpleNameNotStartingWith("Order").and().haveSimpleNameNotContaining("Inner")
            .should().haveSimpleName("Port");
}
