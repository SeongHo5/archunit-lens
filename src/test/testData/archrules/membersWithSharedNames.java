import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class NamedRules {
    @ArchTest static final ArchRule first = classes().should().haveSimpleNameEndingWith("A");
    @ArchTest static final ArchRule second = classes().should().haveSimpleNameEndingWith("B");
    @ArchTest static final ArchRule third = classes().should().haveSimpleNameEndingWith("C");
    @ArchTest static final ArchRule rule = classes().should().haveSimpleNameEndingWith("D");
    @ArchTest static void rule(Object classes) {}

    @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") static class Nested {
        @ArchTest static final ArchRule rule = classes().should().haveSimpleNameEndingWith("E");
    }
}
