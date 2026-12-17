import com.example.annotations.Entity;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_must_not_be_Entity = noClasses()
            .that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(Entity.class);
}
