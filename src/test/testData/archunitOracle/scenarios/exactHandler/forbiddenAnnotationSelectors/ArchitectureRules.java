import com.example.annotations.Aggregate;
import com.example.annotations.Transient;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "")
class ArchitectureRules {
    @ArchTest
    static final ArchRule no_class_is_Transient = noClasses()
            .should().beAnnotatedWith(Transient.class);

    @ArchTest
    static final ArchRule aggregates_must_not_be_Transient = noClasses()
            .that().areAnnotatedWith(Aggregate.class)
            .should().beAnnotatedWith(Transient.class);

    @ArchTest
    static final ArchRule repositories_must_not_be_Transient = noClasses()
            .that().haveSimpleNameEndingWith("Repository")
            .should().beAnnotatedWith(Transient.class);

    @ArchTest
    static final ArchRule domain_or_web_must_not_be_Transient = noClasses()
            .that().resideInAnyPackage("..domain..", "..web..")
            .should().beAnnotatedWith(Transient.class);

    @ArchTest
    static final ArchRule domain_classes_must_not_be_Transient = noClasses()
            .that().resideInAPackage("..domain..").and().areNotInterfaces()
            .should().beAnnotatedWith(Transient.class);

    @ArchTest
    static final ArchRule interfaces_must_not_be_Transient = noClasses()
            .that().areInterfaces()
            .should().beAnnotatedWith(Transient.class);
}
