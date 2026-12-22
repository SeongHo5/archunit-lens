import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MoreArchitectureRules {
    @ArchTest static final ArchRule services_should_end_with_service = classes().that()
            .resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");
}
