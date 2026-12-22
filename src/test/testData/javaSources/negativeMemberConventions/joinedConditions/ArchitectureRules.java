import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_unannotated = noFields().should()
            .notBeAnnotatedWith(com.example.Value.class);
    @ArchTest static final ArchRule no_public_or_static = noMethods().should()
            .bePublic().orShould().beStatic();
}
