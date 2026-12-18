import com.example.infra.Port;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// The targets are classes of the JDK, which ArchUnit reads from their class files. Only interfaces are selected: a
// class depends on java.lang.Object through its implicit superclass (see dependencyRule/implicitObject).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    // javac marks java.util.Locale.IsoCountryCode abstract: its constant bodies implement its abstract method.
    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_abstract_classes = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().haveModifier(JavaModifier.ABSTRACT);

    // javax.lang.model.element.Modifier has a constant body, so it is not final either.
    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_final_classes = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().haveModifier(JavaModifier.FINAL);

    // A class of the JDK does not see Port, so it is not assignable to it and does not implement it.
    @ArchTest
    static final ArchRule app_interfaces_must_not_depend_on_ports = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().areAssignableTo(Port.class);

    @ArchTest
    static final ArchRule app_interfaces_must_only_depend_on_ports = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().areNotAssignableTo(Port.class);

    @ArchTest
    static final ArchRule app_interfaces_must_only_depend_on_implementations_of_Port = noClasses().that().resideInAPackage("..app..")
            .and().areInterfaces()
            .should().dependOnClassesThat().doNotImplement(Port.class);
}
