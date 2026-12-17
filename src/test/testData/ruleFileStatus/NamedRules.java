import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class NamedRules {
    @ArchTest
    static final ArchRule rule = classes().that().resideInAPackage("..service..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static void rule(Object classes) {
    }

    @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") static class Nested {
        @ArchTest
        static final ArchRule rule = classes().that().resideInAPackage("shop...service")
                .should().haveSimpleNameEndingWith("Service");
    }
}
