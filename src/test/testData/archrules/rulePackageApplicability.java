import com.example.applicability.Aggregate;
import com.example.applicability.BaseRepository;
import com.example.applicability.Entity;
import com.example.applicability.Internal;
import com.example.applicability.Util;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClass;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.theClass;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    static String suffix = "Service";

    @ArchTest static final ArchRule exact_suffix = classes().that().resideInAPackage("..svc..")
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule exact_forbidden_annotation = noClasses().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(Entity.class);
    @ArchTest static final ArchRule exact_dependency_ban = noClasses().that().resideInAnyPackage("..domain..", "..app..")
            .should().dependOnClassesThat().resideInAPackage("..infra..");
    @ArchTest static final ArchRule exact_annotation_exclusivity = classes().that().areAnnotatedWith(Aggregate.class)
            .should().notBeAnnotatedWith(Entity.class);
    @ArchTest static final ArchRule exact_interface_naming = classes().that().haveSimpleNameEndingWith("Repository")
            .should().beInterfaces().andShould().beAssignableTo(BaseRepository.class);
    @ArchTest static final ArchRule exact_class_meta_annotation = classes().that().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
    @ArchTest static final ArchRule exact_method_meta_annotation = methods().that().areDeclaredInClassesThat().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
    @ArchTest static final ArchRule exact_code_access = noClasses().should().callMethod(Util.class, "reset");
    @ArchTest static final ArchRule code_access_package_selector = noClasses().that().resideInAPackage("..domain..")
            .should().callMethod(Util.class, "reset");
    @ArchTest static final ArchRule code_access_annotation_selector = noClasses().that().areAnnotatedWith(Aggregate.class)
            .should().callMethod(Util.class, "reset");
    @ArchTest static final ArchRule convention_package_selector = classes().that().resideInAPackage("..svc..").and().areNotInterfaces()
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule convention_without_package_selector = classes().that().areInterfaces()
            .should().haveSimpleNameEndingWith("Api");
    @ArchTest static final ArchRule convention_package_selectors_and = classes().that().resideInAPackage("..svc..")
            .and().resideInAPackage("..impl..")
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule convention_package_selectors_or = classes().that().resideInAPackage("..svc..")
            .or().resideInAPackage("..app..")
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule convention_or_without_package_selector = classes().that().resideInAPackage("..svc..")
            .or().areInterfaces()
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule convention_outside_package_selector = classes().that().resideOutsideOfPackage("..svc..")
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule single_class = theClass("com.example.svc.Order").should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule single_class_by_literal = noClass(Util.class).should().beInterfaces();
    @ArchTest static final ArchRule single_class_of_the_default_package = theClass(Order.class).should().beInterfaces();
    @ArchTest static final ArchRule convention_not_full_name = classes().that().doNotHaveFullyQualifiedName("com.example.svc.Order")
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule unsupported_package_selector = classes().that().resideInAPackage("..svc..")
            .should().haveSimpleNameEndingWith(suffix);
}
