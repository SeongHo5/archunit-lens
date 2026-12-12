import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule order_types_should_be_interfaces =
            classes().that().resideInAPackage("..service.*")
                    .should().beInterfaces();

    @ArchTest
    static final ArchRule registries_should_reside_in_example_modules =
            classes().that().haveSimpleNameEndingWith("Registry")
                    .should().resideInAPackage("com.example.(*)..");

    @ArchTest
    static final ArchRule api_and_web_types_should_not_be_controllers =
            classes().that().resideInAnyPackage("..[api|web]..", "..rest..")
                    .should().haveSimpleNameNotEndingWith("Controller");
}
