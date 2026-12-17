import com.example.annotations.Marker;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule model_entities_are_unmarked = classes()
            .that().resideInAPackage("..model..")
            .should().haveSimpleNameEndingWith("Entity")
            .andShould().notBeAnnotatedWith(Marker.class);
}
