import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    static String dynamicPackage = "..service..";
    @ArchTest static final ArchRule dynamic_predicate = classes().that()
            .resideInAnyPackage("..api..", dynamicPackage)
            .should().beEnums();
}
