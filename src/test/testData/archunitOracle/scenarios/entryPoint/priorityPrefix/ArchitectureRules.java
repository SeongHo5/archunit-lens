import com.example.priority.Marker;
import com.example.priority.internal.Counter;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.Priority;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

import static com.tngtech.archunit.lang.Priority.LOW;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.priority;

// priority(...) before the entry point changes neither the verdict nor the rule description (#159): each rule is
// evaluated on the path of its entry point, with its subject and polarity, as it is without the prefix.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule services_are_public = priority(Priority.HIGH).classes()
            .that().haveSimpleNameEndingWith("Service")
            .should().bePublic();

    @ArchTest
    static final ArchRule no_marked_classes = ArchRuleDefinition.priority(Priority.MEDIUM).noClasses()
            .should().beAnnotatedWith(Marker.class);

    @ArchTest
    static final ArchRule api_does_not_depend_on_internal = priority(LOW).noClasses()
            .that().resideInAPackage("..priority.api..")
            .should().dependOnClassesThat().resideInAPackage("..priority.internal..");

    @ArchTest
    static final ArchRule no_counter_reads = priority(Priority.HIGH).noClasses()
            .should().accessField(Counter.class, "count");

    @ArchTest
    static final ArchRule factory_methods_are_static = priority(Priority.HIGH).methods()
            .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Factory")
            .should().beStatic();

    @ArchTest
    static final ArchRule no_public_internal_methods = priority(LOW).noMethods()
            .that().areDeclaredInClassesThat().resideInAPackage("..priority.internal..")
            .should().bePublic();

    @ArchTest
    static final ArchRule factory_constructors_are_private = priority(Priority.MEDIUM).constructors()
            .that().areDeclaredInClassesThat().haveSimpleNameEndingWith("Factory")
            .should().bePrivate();

    @ArchTest
    static final ArchRule no_marked_fields = priority(Priority.HIGH).noFields()
            .should().beAnnotatedWith(Marker.class)
            .because("markers belong on classes");
}
