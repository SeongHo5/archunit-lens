import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_setters = noMethods().that()
            .areDeclaredInClassesThat().implement(com.example.QueryModel.class)
            .should().haveNameMatching("^set[A-Z].*");
}
