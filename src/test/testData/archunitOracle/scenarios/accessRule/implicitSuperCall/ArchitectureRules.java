import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Every constructor that neither delegates with this(...) nor calls super(...) calls the constructor of the superclass,
// also the one that javac generates: java.lang.Object without an extends clause, java.lang.Enum for an enum,
// java.lang.Record for a record, and the enum for the body of a constant.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_access_Object = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().haveFullyQualifiedName("java.lang.Object");

    @ArchTest
    static final ArchRule app_must_not_access_Enum = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().haveFullyQualifiedName("java.lang.Enum");

    @ArchTest
    static final ArchRule app_must_not_access_Record = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().haveFullyQualifiedName("java.lang.Record");

    @ArchTest
    static final ArchRule app_must_not_access_Base = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().haveSimpleNameEndingWith("Base");

    @ArchTest
    static final ArchRule app_must_not_access_Mode_arrays = noClasses().that().resideInAPackage("..app..")
            .should().accessClassesThat().haveSimpleName("ModeBase[]");
}
