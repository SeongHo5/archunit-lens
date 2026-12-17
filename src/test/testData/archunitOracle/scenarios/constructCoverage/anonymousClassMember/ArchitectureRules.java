import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule model_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..model..")
            .should().bePrivate();

    @ArchTest
    static final ArchRule model_methods_are_not_private = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..model..")
            .should().bePrivate();
}
