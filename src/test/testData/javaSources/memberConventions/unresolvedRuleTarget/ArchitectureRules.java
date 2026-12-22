import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule unresolved_target = methods().that()
            .areMetaAnnotatedWith(com.example.RequestMapping.class)
            .should().haveRawReturnType(com.example.MissingResponse.class);
}
