import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule model_fields_are_not_final = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..model..")
            .should().beFinal();
}
