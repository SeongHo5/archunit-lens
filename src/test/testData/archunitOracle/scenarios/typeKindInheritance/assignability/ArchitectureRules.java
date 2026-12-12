import com.example.kinds.ExtendedImpl;
import com.example.kinds.ExtendedPort;
import com.example.kinds.Port;
import com.example.kinds.PortImpl;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule annotations_are_named_Marker = classes()
            .that().areAnnotations()
            .should().haveSimpleName("Marker");

    @ArchTest
    static final ArchRule other_classes_are_not_interfaces = classes()
            .that().areNotAnnotations().and().resideInAPackage("..kinds..")
            .should().notBeInterfaces();

    @ArchTest
    static final ArchRule ports_implement_Port = classes()
            .that().areAssignableTo(Port.class)
            .should().implement(Port.class);

    @ArchTest
    static final ArchRule non_ports_do_not_implement_Port = classes()
            .that().areNotAssignableTo("com.example.kinds.Port").and().resideInAPackage("..kinds..")
            .should().notImplement("com.example.kinds.Port");

    @ArchTest
    static final ArchRule implementations_are_not_extended_ports = classes()
            .that().implement(Port.class)
            .should().notBeAssignableTo(ExtendedPort.class);

    @ArchTest
    static final ArchRule non_implementations_are_ports = classes()
            .that().doNotImplement(Port.class).and().resideInAPackage("..kinds..")
            .should().beAssignableTo(Port.class);

    @ArchTest
    static final ArchRule supertypes_of_PortImpl_are_interfaces = classes()
            .that().areAssignableFrom(PortImpl.class)
            .should().beInterfaces();

    @ArchTest
    static final ArchRule other_classes_are_not_assignable_from_ExtendedImpl = classes()
            .that().areNotAssignableFrom("com.example.kinds.PortImpl").and().resideInAPackage("..kinds..")
            .should().notBeAssignableFrom(ExtendedImpl.class);

    @ArchTest
    static final ArchRule classes_implement_the_class_BasePort = classes()
            .that().areNotInterfaces().and().resideInAPackage("..kinds..")
            .should().implement("com.example.kinds.BasePort");

    @ArchTest
    static final ArchRule non_implementations_of_the_class_BasePort_are_not_interfaces = classes()
            .that().doNotImplement("com.example.kinds.BasePort").and().resideInAPackage("..kinds..")
            .should().notBeInterfaces();

    @ArchTest
    static final ArchRule interfaces_are_assignable_from_ExtendedImpl = classes()
            .that().areInterfaces().and().resideInAPackage("..kinds..")
            .should().beAssignableFrom(ExtendedImpl.class);
}
