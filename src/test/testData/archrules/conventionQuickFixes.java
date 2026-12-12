import com.example.fixes.Audit;
import com.example.fixes.Marker;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule unmarked = classes().that().resideInAPackage("..fixes.unmarked..")
            .should().notBeAnnotatedWith(Marker.class);
    @ArchTest static final ArchRule unmarked_but_audited = classes().that().resideInAPackage("..fixes.audited..")
            .should().notBeAnnotatedWith(Marker.class).andShould().beMetaAnnotatedWith(Audit.class);
    @ArchTest static final ArchRule not_audited = classes().that().resideInAPackage("..fixes.meta..")
            .should().notBeMetaAnnotatedWith(Audit.class);
    @ArchTest static final ArchRule not_audited_and_named = classes().that().resideInAPackage("..fixes.metaand..")
            .should().notBeMetaAnnotatedWith(Audit.class).andShould().haveSimpleNameStartingWith("Meta");
    @ArchTest static final ArchRule service_interfaces = classes().that().resideInAPackage("..fixes.suffix..")
            .should().haveSimpleNameEndingWith("Service").andShould().beInterfaces();
    @ArchTest static final ArchRule order_services = classes().that().resideInAPackage("..fixes.prefixed..")
            .should().haveSimpleNameEndingWith("Service").andShould().haveSimpleNameStartingWith("Order");
    @ArchTest static final ArchRule no_marked_methods = noMethods().that().areDeclaredInClassesThat().resideInAPackage("..fixes.members..")
            .should().beAnnotatedWith(Marker.class);
    @ArchTest static final ArchRule no_marked_or_static_methods = noMethods().that().areDeclaredInClassesThat().resideInAPackage("..fixes.memberor..")
            .should().beAnnotatedWith(Marker.class).orShould().beStatic();
    @ArchTest static final ArchRule no_marked_fields = noFields().that().areDeclaredInClassesThat().resideInAPackage("..fixes.fields..")
            .should().beAnnotatedWith(Marker.class);
}
