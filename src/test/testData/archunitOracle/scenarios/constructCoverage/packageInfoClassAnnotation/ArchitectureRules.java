import com.example.annotations.Marker;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule model_must_not_be_Marker = noClasses()
            .that().resideInAPackage("..model..")
            .should().beAnnotatedWith(Marker.class);
}
