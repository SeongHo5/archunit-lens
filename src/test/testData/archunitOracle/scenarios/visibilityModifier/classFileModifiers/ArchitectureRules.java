import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule classes_are_public = classes()
            .that().resideInAPackage("..modifiers..")
            .should().bePublic();

    @ArchTest
    static final ArchRule classes_are_not_package_private = classes()
            .that().resideInAPackage("..modifiers..")
            .should().notBePackagePrivate();

    @ArchTest
    static final ArchRule protected_classes_are_static = classes()
            .that().areProtected()
            .should().haveModifier(JavaModifier.STATIC);

    @ArchTest
    static final ArchRule private_classes_are_not_static = classes()
            .that().arePrivate()
            .should().notHaveModifier(JavaModifier.STATIC);

    @ArchTest
    static final ArchRule non_public_classes_are_neither_protected_nor_private = classes()
            .that().areNotPublic().and().resideInAPackage("..modifiers..")
            .should().notBeProtected().andShould().notBePrivate();

    @ArchTest
    static final ArchRule package_private_classes_are_final = classes()
            .that().arePackagePrivate().and().resideInAPackage("..modifiers..")
            .should().haveModifier(JavaModifier.FINAL);

    @ArchTest
    static final ArchRule abstract_classes_are_interfaces = classes()
            .that().haveModifier(JavaModifier.ABSTRACT)
            .should().beInterfaces();

    @ArchTest
    static final ArchRule other_classes_are_not_interfaces = classes()
            .that().doNotHaveModifier(JavaModifier.ABSTRACT).and().resideInAPackage("..modifiers..")
            .should().notBeInterfaces();

    @ArchTest
    static final ArchRule static_classes_are_final = classes()
            .that().haveModifier(JavaModifier.STATIC)
            .should().haveModifier(JavaModifier.FINAL);

    @ArchTest
    static final ArchRule non_static_nested_classes_are_not_synthetic = classes()
            .that().doNotHaveModifier(JavaModifier.STATIC).and().areNestedClasses()
            .should().notHaveModifier(JavaModifier.SYNTHETIC);

    @ArchTest
    static final ArchRule synthetic_classes_are_abstract = classes()
            .that().haveModifier(JavaModifier.SYNTHETIC)
            .should().haveModifier(JavaModifier.ABSTRACT);

    @ArchTest
    static final ArchRule public_classes_are_not_abstract = classes()
            .that().areNotPrivate().and().areNotProtected().and().areNotPackagePrivate()
            .should().notHaveModifier(JavaModifier.ABSTRACT);

    @ArchTest
    static final ArchRule public_classes_are_not_private = classes()
            .that().arePublic()
            .should().notBePrivate();

    @ArchTest
    static final ArchRule protected_classes_are_protected = classes()
            .that().areProtected()
            .should().beProtected();

    @ArchTest
    static final ArchRule member_classes_are_private = classes()
            .that().areMemberClasses()
            .should().bePrivate();

    @ArchTest
    static final ArchRule member_classes_are_package_private = classes()
            .that().areMemberClasses()
            .should().bePackagePrivate();

    @ArchTest
    static final ArchRule nested_classes_are_not_public = classes()
            .that().areNestedClasses()
            .should().notBePublic();
}
