import com.example.domain.Order;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.members;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noCodeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noConstructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMembers;

// Selectors before the conditions of every member subject, with the two acceptance examples of issue #159. A selector
// decides each member of a class on its own, so a class is reported only for a selected member.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule api_methods_are_public = methods()
            .that().areDeclaredInClassesThat().resideInAPackage("..api..")
            .should().bePublic();

    @ArchTest
    static final ArchRule domain_fields_are_private = fields()
            .that().areDeclaredInClassesThat().resideInAPackage("..domain..")
            .should().bePrivate();

    @ArchTest
    static final ArchRule no_domain_field_is_public_or_protected = noFields()
            .that().areDeclaredInClassesThat().resideInAPackage("..domain..")
            .should().bePublic().orShould().beProtected();

    @ArchTest
    static final ArchRule no_domain_constructor_is_public = noConstructors()
            .that().areDeclaredInClassesThat().resideInAPackage("..domain..").and().areNotPrivate()
            .should().bePublic();

    @ArchTest
    static final ArchRule api_code_units_take_no_int = noCodeUnits()
            .that().areDeclaredInClassesThat().resideInAPackage("..api..").and().haveRawParameterTypes(int.class)
            .should().bePublic();

    @ArchTest
    static final ArchRule string_code_units_are_final_named = codeUnits()
            .that().haveRawReturnType(String.class).or().haveRawParameterTypes(String.class)
            .should().haveNameMatching("get.*|<init>");

    @ArchTest
    static final ArchRule members_of_Order_are_not_package_private = members()
            .that().areDeclaredIn(Order.class).and().haveNameNotStartingWith("internal")
            .should().notBePackagePrivate();

    @ArchTest
    static final ArchRule no_member_outside_Order_is_named_id = noMembers()
            .that().areNotDeclaredIn(Order.class)
            .should().haveName("id");
}
