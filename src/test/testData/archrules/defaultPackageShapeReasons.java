import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Annotation targets in the default package, which only a class in the default package can name. */
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class DefaultPackageShapeReasons {
    @ArchTest static final ArchRule forbidden_default_package_annotation = noClasses().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(DefaultMarker.class);
    @ArchTest static final ArchRule exclusivity_default_package_annotation = classes().that().areAnnotatedWith(DefaultMarker.class)
            .should().notBeAnnotatedWith(DefaultTransient.class);
    @ArchTest static final ArchRule class_meta_default_package_annotation = classes().that().areInterfaces()
            .should().notBeMetaAnnotatedWith(DefaultMarker.class);
    @ArchTest static final ArchRule convention_default_package_annotation = classes().that().resideInAPackage("..domain..")
            .should().notBeAnnotatedWith(DefaultMarker.class);
}
