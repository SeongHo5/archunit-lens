import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule triple_dot_dependency_source =
            noClasses().that().resideInAPackage("shop...service")
                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

    @ArchTest
    static final ArchRule double_star_class_suffix =
            classes().that().resideInAPackage("shop.**")
                    .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule double_dot_capture_convention =
            classes().that().resideInAPackage("shop.(..)")
                    .should().beInterfaces();

    @ArchTest
    static final ArchRule brackets_without_alternative_target =
            noClasses().that().resideInAPackage("..service..")
                    .should().dependOnClassesThat().resideInAnyPackage("..infrastructure..", "shop.[infrastructure]");

    @ArchTest
    static final ArchRule service_types_should_not_use_infrastructure =
            noClasses().that().resideInAPackage("..service..")
                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
}
