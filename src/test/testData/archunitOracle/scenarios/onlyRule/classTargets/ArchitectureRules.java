import com.example.app.Legacy;
import com.example.app.Port;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// Targets that facts of the class decide, not its package. Each dependency that the target leaf does not select violates
// the rule, so the facts of allowed classes must be exact as well.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule users_must_not_depend_on_repositories = classes().that().haveSimpleNameEndingWith("User")
            .should().onlyDependOnClassesThat().haveSimpleNameNotEndingWith("Repository");

    @ArchTest
    static final ArchRule users_must_not_access_repositories = classes().that().haveSimpleNameEndingWith("User")
            .should().onlyAccessClassesThat().haveSimpleNameNotEndingWith("Repository");

    @ArchTest
    static final ArchRule users_must_not_depend_on_legacy = classes().that().haveSimpleNameEndingWith("User")
            .should().onlyDependOnClassesThat().areNotAnnotatedWith(Legacy.class);

    @ArchTest
    static final ArchRule users_must_not_depend_on_ports = classes().that().haveSimpleNameEndingWith("User")
            .should().onlyDependOnClassesThat().areNotAssignableTo(Port.class);

    // Only an interface has no implicit superclass, so only one can comply.
    @ArchTest
    static final ArchRule clients_must_only_depend_on_interfaces = classes().that().haveSimpleNameEndingWith("Client")
            .should().onlyDependOnClassesThat().areInterfaces();

    @ArchTest
    static final ArchRule clients_must_only_depend_on_public_classes = classes().that().haveSimpleNameEndingWith("Client")
            .should().onlyDependOnClassesThat().arePublic();

    @ArchTest
    static final ArchRule clients_must_only_depend_on_ports = classes().that().haveSimpleNameEndingWith("Client")
            .should().onlyDependOnClassesThat().areAssignableTo(Port.class);
}
