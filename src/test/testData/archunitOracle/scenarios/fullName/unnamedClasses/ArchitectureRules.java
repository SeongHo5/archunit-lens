import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// javac puts a number into the full name of a local or anonymous class. A pattern that matches the name with every number,
// or with none, is decided without it.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule classes_of_the_package_are_interfaces = classes()
            .that().haveNameMatching("com\\.example\\.unnamed\\..*")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule names_have_no_dollar = classes()
            .should().haveNameMatching("com\\.example\\.unnamed\\.\\w+");

    @ArchTest
    static final ArchRule names_end_with_a_number = classes()
            .should().haveNameMatching(".*\\$\\d+");

    // The number decides this one: javac could have given the first number to any of the classes.
    @ArchTest
    static final ArchRule names_do_not_end_with_1 = classes()
            .should().haveNameNotMatching(".*\\$1");

    @ArchTest
    static final ArchRule names_do_not_end_with_Local = classes()
            .should().haveNameNotMatching(".*Local");

    @ArchTest
    static final ArchRule names_are_outside_of_the_package = classes()
            .should().haveNameMatching("^org\\..*|java\\.[a-z]+\\..*$");

    @ArchTest
    static final ArchRule members_are_interfaces = classes()
            .that().haveNameMatching(".*\\$[A-Z][^$]*")
            .should().beInterfaces();

    @ArchTest
    static final ArchRule names_are_not_Local = classes()
            .should().notHaveFullyQualifiedName("com.example.unnamed.Unnamed$Local");
}
