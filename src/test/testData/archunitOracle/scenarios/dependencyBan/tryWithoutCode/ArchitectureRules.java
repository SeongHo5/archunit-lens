import com.example.infrastructure.InfraLog;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// javac compiles no catch clause of a try block that it generates no code for, so no kind of rule sees the calls in it.
// It writes no class file for a class in the clause of a try block without a statement.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_must_not_depend_on_infrastructure = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

    @ArchTest
    static final ArchRule domain_must_only_depend_on_domain = classes().that().resideInAPackage("..domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("..domain..", "java..");

    @ArchTest
    static final ArchRule domain_must_only_access_domain = classes().that().resideInAPackage("..domain..")
            .should().onlyAccessClassesThat().resideInAnyPackage("..domain..", "java..");

    @ArchTest
    static final ArchRule no_InfraLog_write = noClasses().should().callMethod(InfraLog.class, "write");

    @ArchTest
    static final ArchRule log_methods_are_private = methods().that().haveName("log").should().bePrivate();
}
