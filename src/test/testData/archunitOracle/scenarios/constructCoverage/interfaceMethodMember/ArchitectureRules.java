import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule model_methods_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..model..")
            .should().bePublic();

    @ArchTest
    static final ArchRule model_methods_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..model..")
            .should().beStatic();
}
