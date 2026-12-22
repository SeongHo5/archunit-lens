import com.example.joined.Base;
import com.example.joined.Marked;
import com.example.joined.Port;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// andShould() and orShould() of class conditions, in rules of both polarities (#159). ArchUnit joins them from left to right
// without precedence, so and_then_or and or_then_and differ, and a noClasses() rule forbids the whole joined condition.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule classes_interfaces_or_enums = classes().should().beInterfaces().orShould().beEnums();
    @ArchTest static final ArchRule no_classes_interfaces_or_enums = noClasses().should().beInterfaces().orShould().beEnums();
    @ArchTest static final ArchRule classes_public_and_final = classes().should().bePublic().andShould().haveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule no_classes_public_and_final = noClasses().should().bePublic().andShould().haveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule classes_annotated_or_service = classes().should().beAnnotatedWith(Marked.class).orShould().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule no_classes_annotated_or_service = noClasses().should().beAnnotatedWith(Marked.class).orShould().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule classes_not_public_and_not_annotated = classes().should().notBePublic().andShould().notBeAnnotatedWith(Marked.class);
    @ArchTest static final ArchRule no_classes_not_public_and_not_annotated = noClasses().should().notBePublic().andShould().notBeAnnotatedWith(Marked.class);
    @ArchTest static final ArchRule classes_and_then_or = classes().should().bePublic().andShould().beInterfaces().orShould().beEnums();
    @ArchTest static final ArchRule no_classes_and_then_or = noClasses().should().bePublic().andShould().beInterfaces().orShould().beEnums();
    @ArchTest static final ArchRule classes_or_then_and = classes().should().beInterfaces().orShould().beEnums().andShould().bePublic();
    @ArchTest static final ArchRule no_classes_or_then_and = noClasses().should().beInterfaces().orShould().beEnums().andShould().bePublic();
    @ArchTest static final ArchRule classes_or_of_three = classes().should().beInterfaces().orShould().beRecords().orShould().implement(Port.class);
    @ArchTest static final ArchRule no_classes_or_of_three = noClasses().should().beInterfaces().orShould().beRecords().orShould().implement(Port.class);
    @ArchTest static final ArchRule classes_and_of_three = classes().should().notBeEnums().andShould().notBeRecords().andShould().beTopLevelClasses();
    @ArchTest static final ArchRule no_classes_and_of_three = noClasses().should().notBeEnums().andShould().notBeRecords().andShould().beTopLevelClasses();
    @ArchTest static final ArchRule classes_and_or_and = classes().should().bePublic().andShould().beAssignableTo(Base.class).orShould().beEnums().andShould().beTopLevelClasses();
    @ArchTest static final ArchRule no_classes_and_or_and = noClasses().should().bePublic().andShould().beAssignableTo(Base.class).orShould().beEnums().andShould().beTopLevelClasses();
    @ArchTest static final ArchRule classes_same_side_twice = classes().should().bePublic().orShould().bePublic();
    @ArchTest static final ArchRule no_classes_same_side_twice = noClasses().should().bePublic().orShould().bePublic();
    @ArchTest static final ArchRule selected_classes_are_interfaces_or_enums = classes()
            .that().resideInAPackage("..svc..").should().beInterfaces().orShould().beEnums();
    @ArchTest static final ArchRule selected_classes_are_neither_public_nor_marked = noClasses()
            .that().resideInAPackage("..svc..").should().bePublic().orShould().beAnnotatedWith(Marked.class);
}
