import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().bePrivate();

    @ArchTest
    static final ArchRule methods_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().bePublic();

    @ArchTest
    static final ArchRule methods_are_not_final = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().beFinal();

    @ArchTest
    static final ArchRule fields_are_not_final = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..mem..")
            .should().beFinal();
}
