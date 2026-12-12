import com.example.annotations.Entity;
import com.example.annotations.Transient;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_must_not_be_Transient = noClasses()
            .that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(Transient.class);
    @ArchTest
    static final ArchRule Entity_must_not_be_Transient = classes()
            .that().areAnnotatedWith(Entity.class)
            .should().notBeAnnotatedWith(Transient.class);
}
