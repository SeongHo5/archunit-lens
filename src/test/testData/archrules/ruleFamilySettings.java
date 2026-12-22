import com.example.settings.shared.Aggregate;
import com.example.settings.shared.BasePort;
import com.example.settings.shared.BaseRepository;
import com.example.settings.shared.Entity;
import com.example.settings.shared.Internal;
import com.example.settings.shared.Legacy;
import com.example.settings.shared.Transient;
import com.example.settings.shared.Util;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule exact_suffix = classes().that().resideInAPackage("..settings.suffix..")
            .should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule exact_forbidden_annotation = noClasses().that().resideInAPackage("..settings.forbidden..")
            .should().beAnnotatedWith(Entity.class);
    @ArchTest static final ArchRule exact_annotation_exclusivity = classes().that().areAnnotatedWith(Aggregate.class)
            .should().notBeAnnotatedWith(Transient.class);
    @ArchTest static final ArchRule exact_interface_naming = classes().that().haveSimpleNameEndingWith("Repository")
            .should().beInterfaces().andShould().beAssignableTo(BaseRepository.class);
    @ArchTest static final ArchRule exact_class_meta_annotation = classes().that().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
    @ArchTest static final ArchRule exact_method_meta_annotation = methods().that().areDeclaredInClassesThat().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
    @ArchTest static final ArchRule exact_dependency_ban = noClasses().that().resideInAPackage("..settings.dependency..")
            .should().dependOnClassesThat().resideInAPackage("..settings.infra..");
    @ArchTest static final ArchRule exact_code_access = noClasses().should().callMethod(Util.class, "reset");

    // The same meanings, written so that the convention path parses them.
    @ArchTest static final ArchRule twin_forbidden_annotation = classes().that().resideInAPackage("..settings.twinannotation..")
            .should().notBeAnnotatedWith(Entity.class);
    @ArchTest static final ArchRule twin_interface_naming = classes().that().haveSimpleNameEndingWith("Port")
            .should().beAssignableTo(BasePort.class).andShould().beInterfaces();
    @ArchTest static final ArchRule twin_method_meta_annotation = noMethods().that().areDeclaredInClassesThat().areInterfaces()
            .should().beMetaAnnotatedWith(Legacy.class);

    // Conditions of two rule families.
    @ArchTest static final ArchRule two_families_and = classes().that().resideInAPackage("..settings.both..")
            .should().notBeAnnotatedWith(Entity.class).andShould().haveSimpleNameEndingWith("Record");
    @ArchTest static final ArchRule two_families_or = classes().that().resideInAPackage("..settings.either..")
            .should().beAnnotatedWith(Entity.class).orShould().haveSimpleNameEndingWith("Record");
    @ArchTest static final ArchRule two_families_negative = noClasses().that().resideInAPackage("..settings.neither..")
            .should().beAnnotatedWith(Entity.class).orShould().haveSimpleNameEndingWith("Record");
}
