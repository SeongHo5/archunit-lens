package com.example.reasons;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

/** Chains with the call names of an exact handler shape that the shape rejects, and chains next to those shapes. */
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ExactHandlerShapeReasons {
    static String suffix = "Service";
    static final String[] INFRA_PACKAGES = {"..infra.."};

    static Class<Entity> forbiddenAnnotation() {
        return Entity.class;
    }

    // Package dependency ban
    @ArchTest static final ArchRule dependency_invalid_source_identifier = noClasses().that().resideInAPackage("..domain...")
            .should().dependOnClassesThat().resideInAPackage("..infra..");
    @ArchTest static final ArchRule dependency_target_package_field = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(INFRA_PACKAGES);

    // Class name suffix
    @ArchTest static final ArchRule suffix_field_reference = classes().that().resideInAPackage("..svc..")
            .should().haveSimpleNameEndingWith(suffix);
    @ArchTest static final ArchRule suffix_invalid_identifier = classes().that().resideInAPackage("..svc...")
            .should().haveSimpleNameEndingWith("Service");

    // Forbidden annotation
    @ArchTest static final ArchRule forbidden_annotation_string_target = noClasses().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith("com.example.reasons.Entity");
    @ArchTest static final ArchRule forbidden_annotation_undotted_string = noClasses().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith("Entity");
    @ArchTest static final ArchRule forbidden_annotation_unresolved_literal = noClasses().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(com.example.missing.Entity.class);
    @ArchTest static final ArchRule forbidden_annotation_annotation_selector = noClasses().that().areAnnotatedWith(Aggregate.class)
            .should().beAnnotatedWith(Transient.class);

    // Annotation exclusivity
    @ArchTest static final ArchRule exclusivity_helper_target = classes().that().areAnnotatedWith(Aggregate.class)
            .should().notBeAnnotatedWith(forbiddenAnnotation());
    @ArchTest static final ArchRule exclusivity_undotted_string = classes().that().areAnnotatedWith(Aggregate.class)
            .should().notBeAnnotatedWith("Transient");
    @ArchTest static final ArchRule exclusivity_unresolved_dotted_string = classes().that().areAnnotatedWith(Aggregate.class)
            .should().notBeAnnotatedWith("com.example.missing.Transient");

    // Interface naming
    @ArchTest static final ArchRule interface_naming_unresolved_string = classes().that().haveSimpleNameEndingWith("Repository")
            .should().beInterfaces().andShould().beAssignableTo("com.example.missing.Base");
    @ArchTest static final ArchRule interface_naming_unresolved_literal = classes().that().haveSimpleNameEndingWith("Repository")
            .should().beInterfaces().andShould().beAssignableTo(com.example.missing.Base.class);

    // Class meta-annotation
    @ArchTest static final ArchRule class_meta_helper_target = classes().that().areInterfaces()
            .should().notBeMetaAnnotatedWith(forbiddenAnnotation());
    @ArchTest static final ArchRule class_meta_two_arguments = classes().that().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class, Internal.class);
    @ArchTest static final ArchRule class_meta_unresolved_literal = classes().that().areInterfaces()
            .should().notBeMetaAnnotatedWith(com.example.missing.Proxy.class);
    @ArchTest static final ArchRule class_meta_unresolved_string = classes().that().areInterfaces()
            .should().notBeMetaAnnotatedWith("com.example.missing.Proxy");
    @ArchTest static final ArchRule class_meta_undotted_string = classes().that().areInterfaces()
            .should().notBeMetaAnnotatedWith("Internal");

    // Method meta-annotation
    @ArchTest static final ArchRule method_meta_helper_target = methods().that().areDeclaredInClassesThat().areInterfaces()
            .should().notBeMetaAnnotatedWith(forbiddenAnnotation());
    @ArchTest static final ArchRule method_meta_unresolved_string = methods().that().areDeclaredInClassesThat().areInterfaces()
            .should().notBeMetaAnnotatedWith("com.example.missing.Proxy");

    // Code access
    @ArchTest static final ArchRule code_access_with_package_selector = noClasses().that().resideInAPackage("..domain..")
            .should().callMethod(Util.class, "reset");
    @ArchTest static final ArchRule code_access_with_any_package_selector = noClasses().that().resideInAnyPackage("..domain..", "..app..")
            .should().callMethod(Util.class, "reset");
    @ArchTest static final ArchRule code_access_with_unsupported_selector = noClasses().that().resideInAPackage("..domain..")
            .and().belongToAnyOf(Util.class)
            .should().callMethod(Util.class, "reset");
    @ArchTest static final ArchRule code_access_with_invalid_selector_identifier = noClasses().that().resideInAPackage("..domain...")
            .should().callMethod(Util.class, "reset");
    @ArchTest static final ArchRule code_access_positive = classes()
            .should().callMethod(Util.class, "reset");
    @ArchTest static final ArchRule code_access_mixed_condition = noClasses()
            .should().callMethod(Util.class, "reset").andShould().beAnnotatedWith(Entity.class);
    @ArchTest static final ArchRule code_access_array_owner = noClasses()
            .should().accessField(int[].class, "length");

    // noClasses() with a condition leaf that has no negation
    @ArchTest static final ArchRule no_classes_assignable = noClasses().that().resideInAPackage("..domain..")
            .should().beAssignableTo(BaseRepository.class);
    @ArchTest static final ArchRule no_classes_reside_in_package = noClasses()
            .should().resideInAPackage("..domain..");
    @ArchTest static final ArchRule no_classes_reside_in_any_package = noClasses()
            .should().resideInAnyPackage("..domain..", "..app..");

    // Convention rules with the conditions of the exact shapes
    @ArchTest static final ArchRule convention_undotted_string = classes().that().resideInAPackage("..domain..")
            .should().notBeAnnotatedWith("Transient");
    @ArchTest static final ArchRule convention_meta_unresolved_string = classes().that().areInterfaces().and().resideInAPackage("..api..")
            .should().notBeMetaAnnotatedWith("com.example.missing.Proxy");
    @ArchTest static final ArchRule convention_meta_helper_target = classes().that().areInterfaces().and().resideInAPackage("..api..")
            .should().notBeMetaAnnotatedWith(forbiddenAnnotation());

    // A meta-annotation String target that names no class, in every position that takes one (BUG-43)
    @ArchTest static final ArchRule missing_meta_class_condition_required = classes().that().areInterfaces()
            .should().beMetaAnnotatedWith("com.example.missing.Proxy");
    @ArchTest static final ArchRule missing_meta_class_condition_forbidden = noClasses().that().resideInAPackage("..domain..")
            .should().beMetaAnnotatedWith("com.example.missing.Proxy");
    @ArchTest static final ArchRule missing_meta_class_condition_combined = classes().that().areInterfaces()
            .should().beInterfaces().orShould().notBeMetaAnnotatedWith("com.example.missing.Proxy");
    @ArchTest static final ArchRule missing_meta_class_predicate = classes().that().areMetaAnnotatedWith("com.example.missing.Proxy")
            .should().beInterfaces();
    @ArchTest static final ArchRule missing_meta_class_predicate_negated = classes().that().areNotMetaAnnotatedWith("com.example.missing.Proxy")
            .should().beInterfaces();
    @ArchTest static final ArchRule missing_meta_method_condition_required = methods().that().areDeclaredInClassesThat().areInterfaces()
            .should().beMetaAnnotatedWith("com.example.missing.Proxy");
    @ArchTest static final ArchRule missing_meta_method_condition_forbidden = noMethods()
            .should().beMetaAnnotatedWith("com.example.missing.Proxy");
    @ArchTest static final ArchRule missing_meta_method_predicate = methods().that().areMetaAnnotatedWith("com.example.missing.Proxy")
            .should().beStatic();
    @ArchTest static final ArchRule missing_meta_declaring_class_predicate = methods().that().areDeclaredInClassesThat()
            .areMetaAnnotatedWith("com.example.missing.Proxy")
            .should().beStatic();
    @ArchTest static final ArchRule missing_meta_field_condition = noFields()
            .should().beMetaAnnotatedWith("com.example.missing.Proxy");
    @ArchTest static final ArchRule missing_meta_constructor_condition = constructors()
            .should().notBeMetaAnnotatedWith("com.example.missing.Proxy");
}
