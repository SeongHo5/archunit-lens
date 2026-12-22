import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// A call of clone() on an array accesses the array type, which resides in the package of its element. ArchUnit reads a
// dependency on the element class and on the arrays of fewer dimensions from that call as well, but they are not
// accessed. The arrays are read from fields of Holder, so that no signature of the selected classes names them.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule cloners_must_not_access_infra = noClasses().that().haveSimpleNameStartingWith("Clones")
            .should().accessClassesThat().resideInAPackage("..infra..");

    @ArchTest
    static final ArchRule cloners_must_not_access_Infra = noClasses().that().haveSimpleNameStartingWith("Clones")
            .should().accessClassesThat().haveSimpleName("Infra");

    @ArchTest
    static final ArchRule cloners_must_not_depend_on_Infra = noClasses().that().haveSimpleNameStartingWith("Clones")
            .should().dependOnClassesThat().haveSimpleName("Infra");

    @ArchTest
    static final ArchRule cloners_must_not_access_Infra_arrays = noClasses().that().haveSimpleNameStartingWith("Clones")
            .should().accessClassesThat().haveSimpleName("Infra[]");

    @ArchTest
    static final ArchRule cloners_must_not_access_int_arrays = noClasses().that().haveSimpleNameStartingWith("Clones")
            .should().accessClassesThat().haveSimpleName("int[]");
}
