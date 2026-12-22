import com.example.single.Order;
import com.example.single.OrderRepository;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.Priority;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClass;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.priority;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.theClass;

// theClass(...) and noClass(...) check the one class of the binary name (#159). Every other class would violate the rules, so
// a warning on one is a difference; Order$1, Order$1Local, and Order$Line are named like Order. not_imported names a class of
// the JDK, which is not imported: ArchUnit fails such a rule as a whole and reports no class.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule order_is_an_interface = theClass(Order.class).should().beInterfaces();
    @ArchTest static final ArchRule order_is_public = theClass("com.example.single.Order").should().bePublic();
    @ArchTest static final ArchRule order_is_not_public = noClass(Order.class).should().bePublic();
    @ArchTest static final ArchRule order_is_no_interface = noClass("com.example.single.Order").should().beInterfaces();
    @ArchTest static final ArchRule line_is_an_interface_or_enum = theClass("com.example.single.Order$Line")
            .should().beInterfaces().orShould().beEnums();
    @ArchTest static final ArchRule line_is_not_a_static_member = noClass(Order.Line.class)
            .should().beMemberClasses().andShould().bePackagePrivate();
    @ArchTest static final ArchRule prioritized = priority(Priority.HIGH).theClass(Order.class).should().bePackagePrivate();
    @ArchTest static final ArchRule prioritized_negative = priority(Priority.LOW).noClass(Order.class).should().beTopLevelClasses();
    @ArchTest static final ArchRule order_does_not_depend_on_the_repository = noClass(Order.class)
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository");
    @ArchTest static final ArchRule order_does_not_access_the_repository = noClass("com.example.single.Order")
            .should().accessClassesThat().haveSimpleNameEndingWith("Repository");
    @ArchTest static final ArchRule order_does_not_save = noClass(Order.class).should().callMethod(OrderRepository.class, "save");
    @ArchTest static final ArchRule line_does_not_save = noClass(Order.Line.class).should().callMethod(OrderRepository.class, "save");
    @ArchTest static final ArchRule order_depends_on_java_only = theClass(Order.class)
            .should().onlyDependOnClassesThat().resideInAPackage("java..");
    @ArchTest static final ArchRule order_accesses_java_only = theClass(Order.class)
            .should().onlyAccessClassesThat().resideInAPackage("java..");
    @ArchTest static final ArchRule line_accesses_java_only = theClass("com.example.single.Order$Line")
            .should().onlyAccessClassesThat().resideInAPackage("java..");
    @ArchTest static final ArchRule not_imported = theClass(String.class).should().beInterfaces();
}
