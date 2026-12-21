import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.members;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noCodeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noConstructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMembers;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

// The members of each kind of class, declared or mandated by the language, in a rule of every member subject, of either
// polarity (#159). A static initializer block is a code unit named <clinit>, but no member and no method.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule members_be_public = members().should().bePublic();
    @ArchTest static final ArchRule members_be_private = members().should().bePrivate();
    @ArchTest static final ArchRule members_be_package_private = members().should().bePackagePrivate();
    @ArchTest static final ArchRule members_have_name_matching = members().should().haveNameMatching("[a-z]\\w*");
    @ArchTest static final ArchRule no_members_be_public = noMembers().should().bePublic();
    @ArchTest static final ArchRule no_members_be_private = noMembers().should().bePrivate();
    @ArchTest static final ArchRule no_members_be_package_private = noMembers().should().bePackagePrivate();
    @ArchTest static final ArchRule no_members_have_name_matching = noMembers().should().haveNameMatching("[a-z]\\w*");

    @ArchTest static final ArchRule fields_be_public = fields().should().bePublic();
    @ArchTest static final ArchRule fields_be_private = fields().should().bePrivate();
    @ArchTest static final ArchRule fields_be_package_private = fields().should().bePackagePrivate();
    @ArchTest static final ArchRule fields_be_static = fields().should().beStatic();
    @ArchTest static final ArchRule fields_be_final = fields().should().beFinal();
    @ArchTest static final ArchRule no_fields_be_public = noFields().should().bePublic();
    @ArchTest static final ArchRule no_fields_be_private = noFields().should().bePrivate();
    @ArchTest static final ArchRule no_fields_be_package_private = noFields().should().bePackagePrivate();
    @ArchTest static final ArchRule no_fields_be_static = noFields().should().beStatic();
    @ArchTest static final ArchRule no_fields_be_final = noFields().should().beFinal();

    @ArchTest static final ArchRule code_units_be_public = codeUnits().should().bePublic();
    @ArchTest static final ArchRule code_units_be_private = codeUnits().should().bePrivate();
    @ArchTest static final ArchRule code_units_be_package_private = codeUnits().should().bePackagePrivate();
    @ArchTest static final ArchRule code_units_have_name_matching = codeUnits().should().haveNameMatching("[a-z]\\w*");
    @ArchTest static final ArchRule no_code_units_be_public = noCodeUnits().should().bePublic();
    @ArchTest static final ArchRule no_code_units_be_private = noCodeUnits().should().bePrivate();
    @ArchTest static final ArchRule no_code_units_be_package_private = noCodeUnits().should().bePackagePrivate();
    @ArchTest static final ArchRule no_code_units_have_name_matching = noCodeUnits().should().haveNameMatching("[a-z]\\w*");

    @ArchTest static final ArchRule methods_be_public = methods().should().bePublic();
    @ArchTest static final ArchRule methods_be_private = methods().should().bePrivate();
    @ArchTest static final ArchRule methods_be_package_private = methods().should().bePackagePrivate();
    @ArchTest static final ArchRule methods_be_static = methods().should().beStatic();
    @ArchTest static final ArchRule methods_be_final = methods().should().beFinal();
    @ArchTest static final ArchRule no_methods_be_public = noMethods().should().bePublic();
    @ArchTest static final ArchRule no_methods_be_private = noMethods().should().bePrivate();
    @ArchTest static final ArchRule no_methods_be_package_private = noMethods().should().bePackagePrivate();
    @ArchTest static final ArchRule no_methods_be_static = noMethods().should().beStatic();
    @ArchTest static final ArchRule no_methods_be_final = noMethods().should().beFinal();

    @ArchTest static final ArchRule constructors_be_public = constructors().should().bePublic();
    @ArchTest static final ArchRule constructors_be_private = constructors().should().bePrivate();
    @ArchTest static final ArchRule constructors_be_package_private = constructors().should().bePackagePrivate();
    @ArchTest static final ArchRule no_constructors_be_public = noConstructors().should().bePublic();
    @ArchTest static final ArchRule no_constructors_be_private = noConstructors().should().bePrivate();
    @ArchTest static final ArchRule no_constructors_be_package_private = noConstructors().should().bePackagePrivate();
}
