import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule Line_has_the_binary_name_of_the_member = classes()
            .that().haveSimpleName("Line")
            .should().haveFullyQualifiedName("com.example.fullname.Order$Line");

    @ArchTest
    static final ArchRule no_class_has_the_dotted_name = classes()
            .that().resideInAPackage("..fullname..")
            .should().notHaveFullyQualifiedName("com.example.fullname.Order.Line");

    @ArchTest
    static final ArchRule names_are_capitalized_member_chains = classes()
            .that().resideInAPackage("..fullname..")
            .should().haveNameMatching("com\\.example\\.fullname\\.Order(\\$[A-Z]\\w*)*");

    @ArchTest
    static final ArchRule nested_names_do_not_start_with_help = classes()
            .that().haveNameNotMatching(".*Order").and().resideInAPackage("..fullname..")
            .should().haveSimpleNameNotStartingWith("help");

    @ArchTest
    static final ArchRule classes_other_than_Order_are_not_records = classes()
            .that().doNotHaveFullyQualifiedName("com.example.fullname.Order").and().resideInAPackage("..fullname..")
            .should().notBeRecords();

    @ArchTest
    static final ArchRule nested_types_are_not_named_Order = classes()
            .that().haveNameMatching(".*\\$.*")
            .should().haveNameNotMatching(".*\\.Order");

    @ArchTest
    static final ArchRule only_Order_has_the_name_Order = classes()
            .that().haveFullyQualifiedName("com.example.fullname.Order")
            .should().haveSimpleName("Order");
}
