import com.example.selector.annotation.Audited;
import com.example.selector.type.Describer;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

// Member predicates after that() (#166): each rule has a class that violates it and one that it selects nothing of or
// that satisfies it, for both polarities, constructors, implicit members, and several declaring-class predicates.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    // The example of issue #166.
    @ArchTest
    static final ArchRule no_public_static_setters = noMethods()
            .that().areStatic().and().haveNameMatching("set.*")
            .should().bePublic();

    @ArchTest
    static final ArchRule public_fields_are_not_static = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.modifier..").and().arePublic()
            .should().beStatic();

    @ArchTest
    static final ArchRule non_public_static_fields_are_not_final = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.modifier..").and().areNotPublic().and().areStatic()
            .should().beFinal();

    @ArchTest
    static final ArchRule package_private_final_fields_are_not_static = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.modifier..").and().arePackagePrivate().and().areFinal()
            .should().beStatic();

    @ArchTest
    static final ArchRule public_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.modifier..")
            .and().areNotPackagePrivate().and().areNotPrivate().and().areNotProtected()
            .should().bePrivate();

    @ArchTest
    static final ArchRule protected_or_package_private_constructors_are_private = constructors()
            .that().areProtected().or().arePackagePrivate().and().areDeclaredInClassesThat().resideInAPackage("..selector.modifier..")
            .should().bePrivate();

    @ArchTest
    static final ArchRule private_methods_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.modifier..").and().arePrivate()
            .should().beStatic();

    @ArchTest
    static final ArchRule plain_instance_methods_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.modifier..").and().areNotStatic().and().areNotFinal()
            .should().bePublic();

    @ArchTest
    static final ArchRule methods_named_open_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.name..").and().haveName("open")
            .should().beStatic();

    @ArchTest
    static final ArchRule other_methods_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.name..")
            .and().doNotHaveName("open").and().haveNameNotMatching("set.*")
            .should().beStatic();

    @ArchTest
    static final ArchRule temporary_fields_are_not_public = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.name..")
            .and().haveNameStartingWith("tmp").and().haveNameNotEndingWith("Ok")
            .should().bePublic();

    @ArchTest
    static final ArchRule counting_fields_are_not_public = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.name..")
            .and().haveNameNotStartingWith("tmp").and().haveNameContaining("ount")
            .should().bePublic();

    @ArchTest
    static final ArchRule methods_ending_with_n_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.name..")
            .and().haveNameNotContaining("e").and().haveNameEndingWith("n")
            .should().beStatic();

    @ArchTest
    static final ArchRule constructors_of_Ok_classes_are_private = constructors()
            .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Ok").and().haveName("<init>")
            .should().bePrivate();

    @ArchTest
    static final ArchRule name_methods_have_lower_case_names = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.name..")
            .should().haveNameNotMatching("[a-z]+");

    @ArchTest
    static final ArchRule string_getters_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.type..")
            .and().haveRawReturnType(String.class).and().doNotHaveRawParameterTypes(int.class)
            .should().bePublic();

    @ArchTest
    static final ArchRule methods_not_returning_strings_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.type..").and().doNotHaveRawReturnType(String.class)
            .should().bePublic();

    // ArchUnit names an array type by its JVM name ([Ljava.lang.String;), so this rule keeps the DSL notation.
    @ArchTest
    static final ArchRule varargs_methods_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.type..").and().haveRawParameterTypes(int.class, String[].class)
            .should().beStatic();

    @ArchTest
    static final ArchRule int_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.type..").and().haveRawParameterTypes(int.class)
            .should().bePrivate();

    @ArchTest
    static final ArchRule string_fields_are_not_static = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.type..").and().haveRawType(String.class)
            .should().beStatic();

    @ArchTest
    static final ArchRule other_fields_are_not_static = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.type..").and().doNotHaveRawType(String.class)
            .should().beStatic();

    @ArchTest
    static final ArchRule describer_methods_are_not_public = noMethods()
            .that().areDeclaredIn(Describer.class)
            .should().bePublic();

    @ArchTest
    static final ArchRule other_string_methods_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.type..")
            .and().areNotDeclaredIn(Describer.class).and().haveRawReturnType(String.class)
            .should().bePublic();

    @ArchTest
    static final ArchRule unaudited_methods_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.annotation..").and().areNotAnnotatedWith(Audited.class)
            .should().bePublic();

    @ArchTest
    static final ArchRule methods_without_audit_meta_annotation_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.annotation..").and().areNotMetaAnnotatedWith(Audited.class)
            .should().bePublic();

    @ArchTest
    static final ArchRule unaudited_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.annotation..").and().areNotAnnotatedWith(Audited.class)
            .should().bePrivate();

    @ArchTest
    static final ArchRule audited_methods_are_static = methods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.annotation..").and().areAnnotatedWith(Audited.class)
            .should().beStatic();

    @ArchTest
    static final ArchRule repository_deletions_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Repo")
            .or().areDeclaredInClassesThat().areInterfaces()
            .and().haveNameContaining("delete")
            .should().bePublic();

    @ArchTest
    static final ArchRule public_helpers_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.combination..")
            .and().areDeclaredInClassesThat().areNotInterfaces()
            .and().arePublic().or().haveName("save")
            .should().beStatic();

    @ArchTest
    static final ArchRule string_parameter_methods_are_not_static = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.implicit..").and().haveRawParameterTypes(String.class)
            .should().beStatic();

    @ArchTest
    static final ArchRule x_accessors_are_not_public = noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.implicit..").and().haveName("x")
            .should().bePublic();

    @ArchTest
    static final ArchRule public_implicit_constructors_are_private = constructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..selector.implicit..").and().arePublic()
            .should().bePrivate();
}
