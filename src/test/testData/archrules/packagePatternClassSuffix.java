import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule order_types_should_end_with_service =
            classes().that().resideInAPackage("..service.*")
                    .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule example_modules_should_end_with_component =
            classes().that().resideInAPackage("com.example.(*)..")
                    .should().haveSimpleNameEndingWith("Component");

    @ArchTest
    static final ArchRule api_and_web_types_should_end_with_endpoint =
            classes().that().resideInAPackage("..[api|web]..")
                    .should().haveSimpleNameEndingWith("Endpoint");
}
