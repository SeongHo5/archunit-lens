import com.example.annotations.ClassMarker;
import com.example.annotations.Composed;
import com.example.annotations.Marker;
import com.example.annotations.PackageMarker;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_pkg_is_Marker = noClasses()
            .that().resideInAPackage("..pkg..")
            .should().beAnnotatedWith(Marker.class);

    @ArchTest
    static final ArchRule no_pkg_is_ClassMarker = noClasses()
            .that().resideInAPackage("..pkg..")
            .should().beAnnotatedWith(ClassMarker.class);

    @ArchTest
    static final ArchRule no_pkg_is_PackageMarker = noClasses()
            .that().resideInAPackage("..pkg..")
            .should().beAnnotatedWith(PackageMarker.class);

    @ArchTest
    static final ArchRule no_pkg_is_Composed = noClasses()
            .that().resideInAPackage("..pkg..")
            .should().beAnnotatedWith(Composed.class);

    @ArchTest
    static final ArchRule no_pkg_except_package_info_is_Marker = noClasses()
            .that().resideInAPackage("..pkg..").and().doNotHaveSimpleName("package-info")
            .should().beAnnotatedWith(Marker.class);

    @ArchTest
    static final ArchRule pkg_are_not_Marker = classes()
            .that().resideInAPackage("..pkg..")
            .should().notBeAnnotatedWith(Marker.class);

    @ArchTest
    static final ArchRule pkg_except_package_info_are_not_Marker = classes()
            .that().resideInAPackage("..pkg..").and().doNotHaveSimpleName("package-info")
            .should().notBeAnnotatedWith(Marker.class);

    @ArchTest
    static final ArchRule pkg_are_Marker = classes()
            .that().resideInAPackage("..pkg..")
            .should().beAnnotatedWith(Marker.class);

    @ArchTest
    static final ArchRule Marker_classes_end_with_Info = classes()
            .that().areAnnotatedWith(Marker.class)
            .should().haveSimpleNameEndingWith("Info");

    @ArchTest
    static final ArchRule meta_Marker_classes_end_with_Info = classes()
            .that().areMetaAnnotatedWith(Marker.class)
            .should().haveSimpleNameEndingWith("Info");
}
