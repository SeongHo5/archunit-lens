import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.example.RequestMapping;
import com.example.RestController;
import com.example.ResponseEntity;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule unresolved_candidate = methods().that()
            .areMetaAnnotatedWith(RequestMapping.class)
            .or().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
            .should().haveRawReturnType(ResponseEntity.class);
}
