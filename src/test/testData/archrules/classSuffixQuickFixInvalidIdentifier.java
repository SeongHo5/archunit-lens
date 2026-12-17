import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule dash_classes_end_with_dash_Impl =
            classes().that().resideInAPackage("..dash..")
                    .should().haveSimpleNameEndingWith("-Impl");

    @ArchTest
    static final ArchRule plain_classes_end_with_Impl =
            classes().that().resideInAPackage("..plain..")
                    .should().haveSimpleNameEndingWith("Impl");
}
