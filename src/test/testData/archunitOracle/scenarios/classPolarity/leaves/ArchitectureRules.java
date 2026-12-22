import com.example.polarity.Base;
import com.example.polarity.Marked;
import com.example.polarity.OrderService;
import com.example.polarity.Port;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Every class condition that classes() takes, forbidden by noClasses() (#159). Each condition and its negated form are both
// rules, so every class violates one of the two, and the other class is the control of each warning.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_class_be_annotated_with = noClasses().should().beAnnotatedWith(Marked.class);
    @ArchTest static final ArchRule no_class_not_be_annotated_with = noClasses().should().notBeAnnotatedWith(Marked.class);
    @ArchTest static final ArchRule no_class_be_meta_annotated_with = noClasses().should().beMetaAnnotatedWith(Marked.class);
    @ArchTest static final ArchRule no_class_not_be_meta_annotated_with = noClasses().should().notBeMetaAnnotatedWith(Marked.class);
    @ArchTest static final ArchRule no_class_reside_in_a_package = noClasses().should().resideInAPackage("..polarity.api..");
    @ArchTest static final ArchRule no_class_reside_in_any_package = noClasses().should().resideInAnyPackage("..polarity.api..", "..other..");
    @ArchTest static final ArchRule no_class_reside_outside_of_package = noClasses().should().resideOutsideOfPackage("..polarity.api..");
    @ArchTest static final ArchRule no_class_reside_outside_of_packages = noClasses().should().resideOutsideOfPackages("..polarity.api..", "..other..");
    @ArchTest static final ArchRule no_class_have_simple_name_ending_with = noClasses().should().haveSimpleNameEndingWith("Service");
    @ArchTest static final ArchRule no_class_have_simple_name_not_ending_with = noClasses().should().haveSimpleNameNotEndingWith("Service");
    @ArchTest static final ArchRule no_class_have_simple_name = noClasses().should().haveSimpleName("OrderService");
    @ArchTest static final ArchRule no_class_not_have_simple_name = noClasses().should().notHaveSimpleName("OrderService");
    @ArchTest static final ArchRule no_class_have_simple_name_starting_with = noClasses().should().haveSimpleNameStartingWith("Order");
    @ArchTest static final ArchRule no_class_have_simple_name_not_starting_with = noClasses().should().haveSimpleNameNotStartingWith("Order");
    @ArchTest static final ArchRule no_class_have_simple_name_containing = noClasses().should().haveSimpleNameContaining("rder");
    @ArchTest static final ArchRule no_class_have_simple_name_not_containing = noClasses().should().haveSimpleNameNotContaining("rder");
    @ArchTest static final ArchRule no_class_have_fully_qualified_name = noClasses().should().haveFullyQualifiedName("com.example.polarity.Outer$Member");
    @ArchTest static final ArchRule no_class_not_have_fully_qualified_name = noClasses().should().notHaveFullyQualifiedName("com.example.polarity.Outer$Member");
    @ArchTest static final ArchRule no_class_have_name_matching = noClasses().should().haveNameMatching(".*\\$Member");
    @ArchTest static final ArchRule no_class_have_name_not_matching = noClasses().should().haveNameNotMatching(".*\\$Member");
    @ArchTest static final ArchRule no_class_be_interfaces = noClasses().should().beInterfaces();
    @ArchTest static final ArchRule no_class_not_be_interfaces = noClasses().should().notBeInterfaces();
    @ArchTest static final ArchRule no_class_be_enums = noClasses().should().beEnums();
    @ArchTest static final ArchRule no_class_not_be_enums = noClasses().should().notBeEnums();
    @ArchTest static final ArchRule no_class_be_records = noClasses().should().beRecords();
    @ArchTest static final ArchRule no_class_not_be_records = noClasses().should().notBeRecords();
    @ArchTest static final ArchRule no_class_be_top_level_classes = noClasses().should().beTopLevelClasses();
    @ArchTest static final ArchRule no_class_not_be_top_level_classes = noClasses().should().notBeTopLevelClasses();
    @ArchTest static final ArchRule no_class_be_nested_classes = noClasses().should().beNestedClasses();
    @ArchTest static final ArchRule no_class_not_be_nested_classes = noClasses().should().notBeNestedClasses();
    @ArchTest static final ArchRule no_class_be_member_classes = noClasses().should().beMemberClasses();
    @ArchTest static final ArchRule no_class_not_be_member_classes = noClasses().should().notBeMemberClasses();
    @ArchTest static final ArchRule no_class_be_inner_classes = noClasses().should().beInnerClasses();
    @ArchTest static final ArchRule no_class_not_be_inner_classes = noClasses().should().notBeInnerClasses();
    @ArchTest static final ArchRule no_class_be_anonymous_classes = noClasses().should().beAnonymousClasses();
    @ArchTest static final ArchRule no_class_not_be_anonymous_classes = noClasses().should().notBeAnonymousClasses();
    @ArchTest static final ArchRule no_class_be_local_classes = noClasses().should().beLocalClasses();
    @ArchTest static final ArchRule no_class_not_be_local_classes = noClasses().should().notBeLocalClasses();
    @ArchTest static final ArchRule no_class_be_public = noClasses().should().bePublic();
    @ArchTest static final ArchRule no_class_not_be_public = noClasses().should().notBePublic();
    @ArchTest static final ArchRule no_class_be_protected = noClasses().should().beProtected();
    @ArchTest static final ArchRule no_class_not_be_protected = noClasses().should().notBeProtected();
    @ArchTest static final ArchRule no_class_be_package_private = noClasses().should().bePackagePrivate();
    @ArchTest static final ArchRule no_class_not_be_package_private = noClasses().should().notBePackagePrivate();
    @ArchTest static final ArchRule no_class_be_private = noClasses().should().bePrivate();
    @ArchTest static final ArchRule no_class_not_be_private = noClasses().should().notBePrivate();
    @ArchTest static final ArchRule no_class_have_modifier = noClasses().should().haveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule no_class_not_have_modifier = noClasses().should().notHaveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule no_class_be_assignable_to = noClasses().should().beAssignableTo(Base.class);
    @ArchTest static final ArchRule no_class_not_be_assignable_to = noClasses().should().notBeAssignableTo(Base.class);
    @ArchTest static final ArchRule no_class_be_assignable_from = noClasses().should().beAssignableFrom(OrderService.class);
    @ArchTest static final ArchRule no_class_not_be_assignable_from = noClasses().should().notBeAssignableFrom(OrderService.class);
    @ArchTest static final ArchRule no_class_implement = noClasses().should().implement(Port.class);
    @ArchTest static final ArchRule no_class_not_implement = noClasses().should().notImplement(Port.class);
}
