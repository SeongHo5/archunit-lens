import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// The usual form of the rule: a layer may use itself and the JDK. The implicit superclass, the types of mandated members,
// and the calls that javac generates on java.lang and java.util classes are all allowed.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_must_only_depend_on_domain_and_java = classes().that().resideInAPackage("..domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("..domain..", "java..");

    @ArchTest
    static final ArchRule domain_must_only_access_domain_and_java = classes().that().resideInAPackage("..domain..")
            .should().onlyAccessClassesThat().resideInAnyPackage("..domain..", "java..");

    @ArchTest
    static final ArchRule domain_must_only_depend_outside_infra = classes().that().resideInAPackage("..domain..")
            .should().onlyDependOnClassesThat().resideOutsideOfPackage("..infra..");
}
