import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_field_injection = noFields().that()
            .areDeclaredInClassesThat().areMetaAnnotatedWith(com.example.Component.class)
            .should().beMetaAnnotatedWith(com.example.Autowired.class);
}
