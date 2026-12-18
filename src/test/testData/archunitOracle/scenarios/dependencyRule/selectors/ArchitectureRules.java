import com.example.marker.Marked;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_class_may_depend_on_infra = noClasses()
            .should().dependOnClassesThat().resideInAPackage("..infra..");

    @ArchTest
    static final ArchRule services_must_not_depend_on_infra = noClasses().that().haveSimpleNameEndingWith("Service")
            .should().dependOnClassesThat().resideInAPackage("..infra..");

    @ArchTest
    static final ArchRule marked_app_classes_must_not_depend_on_infra = noClasses().that().resideInAPackage("..app..")
            .and().areAnnotatedWith(Marked.class)
            .should().dependOnClassesThat().resideInAPackage("..infra..");

    @ArchTest
    static final ArchRule services_or_marked_classes_must_not_depend_on_infra = noClasses().that().haveSimpleNameEndingWith("Service")
            .or().areAnnotatedWith(Marked.class)
            .should().dependOnClassesThat().resideInAPackage("..infra..");

    @ArchTest
    static final ArchRule package_info_must_not_depend_on_markers = noClasses().that().haveSimpleName("package-info")
            .should().dependOnClassesThat().resideInAPackage("..marker..");
}
