import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.stereotype.Service;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.example.domain")
class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_should_not_be_service =
            noClasses().that().resideInAPackage("..other..")
                    .should().beAnnotatedWith(Service.class);
}
