import com.example.infra.Legacy;
import com.example.infra.Port;
import com.example.infra.PortImpl;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_depend_on_adapters = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Adapter");

    @ArchTest
    static final ArchRule app_must_not_depend_on_legacy_classes = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().areAnnotatedWith(Legacy.class);

    @ArchTest
    static final ArchRule app_must_not_depend_on_ports = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().areAssignableTo(Port.class);

    @ArchTest
    static final ArchRule app_must_not_depend_on_interfaces = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().areInterfaces();

    @ArchTest
    static final ArchRule app_must_not_depend_on_Exact = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().haveFullyQualifiedName("com.example.infra.Exact");

    // ArchUnit finds PortImpl among the imported subclasses of the target. Only interfaces are selected: a class
    // depends on java.lang.Object, a supertype of PortImpl, through its implicit superclass (see dependencyRule/implicitObject).
    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_supertypes_of_PortImpl = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().areAssignableFrom(PortImpl.class);

    @ArchTest
    static final ArchRule app_must_only_depend_inward = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().resideOutsideOfPackages("com.example.app..", "java..");
}
