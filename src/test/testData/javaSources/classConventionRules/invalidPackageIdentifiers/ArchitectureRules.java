import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule invalid_middle_predicate = classes().that()
            .resideInAPackage("com...service").should().beEnums();
    @ArchTest static final ArchRule invalid_star_condition = classes().that().areNotEnums()
            .should().resideInAPackage("com.**.service");
    @ArchTest static final ArchRule invalid_middle_condition = classes().that().areNotEnums()
            .should().resideInAPackage("com.(..).service");
    @ArchTest static final ArchRule invalid_any_condition = classes().that().areNotEnums()
            .should().resideInAnyPackage("com.[service]", "..allowed..");
    @ArchTest static final ArchRule valid_wildcard_control = classes().that()
            .resideInAPackage("com.*").should().beEnums();
}
