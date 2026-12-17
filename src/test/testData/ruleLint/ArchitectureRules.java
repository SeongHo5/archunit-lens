package com.example.lint;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.name;
import static com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner;
import static com.tngtech.archunit.core.domain.properties.HasParameterTypes.Predicates.rawParameterTypes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

// Every defective rule has a similar correct rule next to it that the rule lint must not report.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    static final String VALID_PACKAGE = "..domain..";
    static final String INVALID_PACKAGE = "com...domain";

    // Package identifiers that ArchUnit's PackageMatcher rejects.
    @ArchTest static final ArchRule invalid_package = classes().that().resideInAPackage("com...service").should().bePublic();
    @ArchTest static final ArchRule valid_package = classes().that().resideInAPackage("com..service").should().bePublic();
    @ArchTest static final ArchRule invalid_any_package = noClasses().that().resideInAnyPackage("..api..", "com.(..)")
            .should().dependOnClassesThat().resideOutsideOfPackage("com.[a]");
    @ArchTest static final ArchRule invalid_constant = classes().that().resideInAPackage(INVALID_PACKAGE).should().bePublic();
    @ArchTest static final ArchRule valid_constant = classes().that().resideInAPackage(VALID_PACKAGE).should().bePublic();
    @ArchTest static final ArchRule invalid_predicate = classes().that(com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage("com.**"))
            .should().bePublic();
    @ArchTest static final ArchRule invalid_slices = slices().matching("com.((*))..").should().beFreeOfCycles();
    @ArchTest static final ArchRule valid_slices = slices().matching("com.(*)..").should().beFreeOfCycles();
    // The first adapter argument is the adapter name, not a package identifier.
    @ArchTest static final ArchRule invalid_adapter = onionArchitecture().domainModels("..model..").domainServices("..domain..")
            .applicationServices("..app..").adapter("com...name", "com...adapter");
    @ArchTest static final ArchRule lambda_body = classes().that(com.tngtech.archunit.base.DescribedPredicate.describe("in a broken package",
            javaClass -> com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage("com...lambda").test(javaClass)))
            .should().bePublic();
    @ArchTest static final ArchRule project_helpers = classes().that(Helpers.resideInAPackage("com...helper"))
            .should().resideInAPackage(Helpers.packageOf("com...helper"));

    // SOURCE-retained annotations.
    @ArchTest static final ArchRule source_class_literal = noClasses().should().beAnnotatedWith(SourceOnly.class);
    @ArchTest static final ArchRule source_name = classes().that().areAnnotatedWith("com.example.lint.SourceOnly").should().bePublic();
    @ArchTest static final ArchRule source_meta = noClasses().should().beMetaAnnotatedWith(SourceOnly.class);
    @ArchTest static final ArchRule source_compiled = noMethods().should().beAnnotatedWith(Override.class);
    @ArchTest static final ArchRule class_retained = noClasses().should().beAnnotatedWith(ClassRetained.class);
    @ArchTest static final ArchRule runtime_compiled = noClasses().should().beAnnotatedWith(Deprecated.class);
    @ArchTest static final ArchRule unresolved_retention = noClasses().should().beAnnotatedWith(UnresolvedRetention.class);
    @ArchTest static final ArchRule unresolved_annotation = noClasses().should().beAnnotatedWith(MissingAnnotation.class);
    @ArchTest static final ArchRule unresolved_annotation_name = noClasses().should().notBeAnnotatedWith("com.example.lint.MissingAnnotation");

    // Nested types named in dot notation where ArchUnit compares binary names.
    @ArchTest static final ArchRule nested_dot = classes().should().beAssignableTo("com.example.lint.Outer.Nested");
    @ArchTest static final ArchRule nested_binary = classes().should().beAssignableTo("com.example.lint.Outer$Nested");
    @ArchTest static final ArchRule top_level_name = classes().should().beAssignableTo("com.example.lint.Base");
    @ArchTest static final ArchRule nested_annotation_dot = noClasses().should().beAnnotatedWith("com.example.lint.Outer.NestedMarker");
    @ArchTest static final ArchRule nested_owner_dot = noClasses().should().callMethod("com.example.lint.Outer.Nested", "toString");
    @ArchTest static final ArchRule nested_throws_dot = codeUnits().that().doNotDeclareThrowableOfType("com.example.lint.Outer.NestedFailure")
            .should().bePublic();
    @ArchTest static final ArchRule nested_throws_binary = codeUnits().that().doNotDeclareThrowableOfType("com.example.lint.Outer$NestedFailure")
            .should().bePublic();
    @ArchTest static final ArchRule binary_name_exists = classes().should().beAssignableTo("com.example.clash.Holder.Inner");

    // Exact owners that have subtypes.
    @ArchTest static final ArchRule owner_with_subtype = noClasses().should().callMethod(Base.class, "work");
    @ArchTest static final ArchRule field_owner_with_subtype = noClasses().should().accessField(Base.class, "counter");
    @ArchTest static final ArchRule string_owner_with_subtype = noClasses().should().callMethod("com.example.lint.Base", "work");
    @ArchTest static final ArchRule owner_with_parameters = noClasses().should().callMethod(Base.class, "work", String.class);
    @ArchTest static final ArchRule string_owner_with_parameters = noClasses().should()
            .callMethod("com.example.lint.Base", "work", "java.lang.String");
    @ArchTest static final ArchRule compiled_owner_with_subtype = noClasses().should().callMethod(Throwable.class, "printStackTrace");
    @ArchTest static final ArchRule object_owner = noClasses().should().callMethod(Object.class, "hashCode");
    // Base does not override hashCode, so javac records Object as the owner of every such call; Base overrides toString.
    @ArchTest static final ArchRule object_method_owner = noClasses().should().callMethod(Base.class, "hashCode");
    @ArchTest static final ArchRule overridden_object_method_owner = noClasses().should().callMethod(Base.class, "toString");
    // Base declares only the overload equals(Base), so a call of equals(Object) always has the owner Object.
    @ArchTest static final ArchRule object_method_beside_overload = noClasses().should().callMethod(Base.class, "equals", Object.class);
    @ArchTest static final ArchRule object_method_beside_overload_name = noClasses().should()
            .callMethod("com.example.lint.Base", "equals", "java.lang.Object");
    @ArchTest static final ArchRule own_overload_owner = noClasses().should().callMethod(Base.class, "equals", Base.class);
    @ArchTest static final ArchRule final_owner = noClasses().should().callMethod(String.class, "length");
    @ArchTest static final ArchRule owner_without_subtype = noClasses().should().callMethod(Sub.class, "work");
    @ArchTest static final ArchRule private_member = noClasses().should().callMethod(Base.class, "hidden");
    @ArchTest static final ArchRule interface_owner = noClasses().should().callMethod(Api.class, "run");
    @ArchTest static final ArchRule interface_static_method = noClasses().should().callMethod(Api.class, "create");
    @ArchTest static final ArchRule interface_object_method = noClasses().should().callMethod(Api.class, "hashCode");
    @ArchTest static final ArchRule constructor_owner = noClasses().should().callConstructor(Base.class);
    @ArchTest static final ArchRule unresolved_owner = noClasses().should().callMethod(MissingOwner.class, "work");
    @ArchTest static final ArchRule where_form = noClasses().should()
            .callMethodWhere(target(rawParameterTypes(new String[0])).and(target(owner(assignableTo(Base.class)))).and(target(name("work"))));

    // @ArchTest fields that are not static final: ArchUnit runs them, so their rules are checked too.
    @ArchTest static ArchRule not_final = classes().that().resideInAPackage("com...mutable").should().bePublic();
    @ArchTest final ArchRule not_static = classes().that().resideInAPackage("com...instance").should().bePublic();

    // Not an @ArchTest field, so not a rule that ArchUnit runs.
    static final ArchRule not_a_rule = classes().that().resideInAPackage("com...unused").should().bePublic();
}
