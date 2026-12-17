import com.example.wording.annotations.Marker;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Pins ArchUnit's rule description of class leaf forms that no other scenario uses (#180).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule services_are_meta_annotated_with_Marker = classes()
            .that().resideInAPackage("..svc..")
            .should().beMetaAnnotatedWith(Marker.class);

    @ArchTest
    static final ArchRule unmarked_services_are_not_interfaces = classes()
            .that().areNotMetaAnnotatedWith(Marker.class).and().resideInAPackage("..svc..")
            .should().notBeInterfaces();

    @ArchTest
    static final ArchRule record_named_classes_are_records = classes()
            .that().haveSimpleNameEndingWith("Record")
            .should().beRecords();

    @ArchTest
    static final ArchRule records_end_with_Record = classes()
            .that().areRecords()
            .should().haveSimpleNameEndingWith("Record");

    @ArchTest
    static final ArchRule model_classes_that_are_not_records_end_with_Entity = classes()
            .that().areNotRecords().and().resideInAPackage("..model..")
            .should().haveSimpleNameEndingWith("Entity");

    @ArchTest
    static final ArchRule services_reside_in_a_listed_package = classes()
            .that().haveSimpleNameEndingWith("Service")
            .should().resideInAnyPackage("..svc..");

    @ArchTest
    static final ArchRule app_does_not_depend_on_infra_or_other = noClasses()
            .that().resideInAPackage("..app..")
            .should().dependOnClassesThat().resideInAnyPackage("..infra..", "..other..");
}
