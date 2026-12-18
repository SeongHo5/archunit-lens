import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// What javac writes for an enum and a record without a source element: the implicit superclass java.lang.Enum or
// java.lang.Record, and the signatures of the mandated members, valueOf(String) and the E[] of values() of an enum and
// equals(Object) of a record (known differences).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_depend_on_Enum = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().haveSimpleName("Enum");

    @ArchTest
    static final ArchRule app_must_not_depend_on_Record = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().haveSimpleName("Record");

    @ArchTest
    static final ArchRule app_must_not_depend_on_String = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().haveSimpleName("String");

    @ArchTest
    static final ArchRule app_must_not_depend_on_Mode_arrays = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().haveSimpleName("Mode[]");

    @ArchTest
    static final ArchRule app_must_not_depend_on_Object = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().haveSimpleName("Object");
}
