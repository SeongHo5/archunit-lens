import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Classes that javac writes without a source element: the class Switching$1 of the case numbers of an enum switch and the
// class AssertingPort$1 of the field $assertionsDisabled of an interface (#159). ArchUnit Lens does not evaluate them, so
// each violation of one is a known difference; the rules that they satisfy tell their facts. The class of an anonymous
// class in the source is the control.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule classes_have_a_name_ending_with_ing = classes().should().haveSimpleNameEndingWith("ing");
    @ArchTest static final ArchRule classes_are_public = classes().should().bePublic();
    @ArchTest static final ArchRule classes_are_top_level = classes().should().beTopLevelClasses();
    @ArchTest static final ArchRule no_anonymous_class = noClasses().should().beAnonymousClasses();
    @ArchTest static final ArchRule no_nested_class = noClasses().should().beNestedClasses();
    @ArchTest static final ArchRule no_static_class = noClasses().should().haveModifier(JavaModifier.STATIC);
    @ArchTest static final ArchRule no_synthetic_class = noClasses().should().haveModifier(JavaModifier.SYNTHETIC);
    @ArchTest static final ArchRule no_package_private_class = noClasses().should().bePackagePrivate();
    @ArchTest static final ArchRule no_numbered_class = noClasses().should().haveNameMatching(".*[0-9]");
    @ArchTest static final ArchRule no_object = noClasses().should().beAssignableTo(Object.class);
    @ArchTest static final ArchRule anonymous_classes_are_public_or_interfaces = classes().that().areAnonymousClasses().should().bePublic().orShould().beInterfaces();
    @ArchTest static final ArchRule no_member_class = noClasses().should().beMemberClasses();
    @ArchTest static final ArchRule no_local_class = noClasses().should().beLocalClasses();
    @ArchTest static final ArchRule no_inner_class = noClasses().should().beInnerClasses();
    @ArchTest static final ArchRule no_final_class = noClasses().should().haveModifier(JavaModifier.FINAL);
    @ArchTest static final ArchRule no_abstract_class = noClasses().should().haveModifier(JavaModifier.ABSTRACT);
    @ArchTest static final ArchRule no_private_class = noClasses().should().bePrivate();
    @ArchTest static final ArchRule no_annotated_class = noClasses().should().beAnnotatedWith(Deprecated.class);
    @ArchTest static final ArchRule no_comparable_class = noClasses().should().implement(Comparable.class);
    @ArchTest static final ArchRule no_enum_or_record = noClasses().should().beEnums().orShould().beRecords();
    @ArchTest static final ArchRule no_interface = noClasses().should().beInterfaces();
}
