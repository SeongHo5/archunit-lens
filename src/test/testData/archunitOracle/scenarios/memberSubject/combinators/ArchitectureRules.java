import com.example.combination.Audited;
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

// andShould() and orShould() in a rule of every member subject, of either polarity, which ArchUnit joins from left to
// right (#159). A member of a class is public or not, named in lower case or not, and audited or not. Every
// constructor is named <init>, so the constructor rules join visibility and annotation conditions only.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule members_and = members().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule members_or = members().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule members_and_then_or = members().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>").orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule members_or_then_and = members().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>").andShould().notBeAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_members_and = noMembers().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule no_members_or = noMembers().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule no_members_and_then_or = noMembers().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>").orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_members_or_then_and = noMembers().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>").andShould().notBeAnnotatedWith(Audited.class);

    @ArchTest static final ArchRule fields_and = fields().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule fields_or = fields().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule fields_and_then_or = fields().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>").orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule fields_or_then_and = fields().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>").andShould().notBeAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_fields_and = noFields().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule no_fields_or = noFields().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule no_fields_and_then_or = noFields().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>").orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_fields_or_then_and = noFields().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>").andShould().notBeAnnotatedWith(Audited.class);

    @ArchTest static final ArchRule code_units_and = codeUnits().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule code_units_or = codeUnits().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule code_units_and_then_or = codeUnits().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>").orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule code_units_or_then_and = codeUnits().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>").andShould().notBeAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_code_units_and = noCodeUnits().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule no_code_units_or = noCodeUnits().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule no_code_units_and_then_or = noCodeUnits().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>").orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_code_units_or_then_and = noCodeUnits().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>").andShould().notBeAnnotatedWith(Audited.class);

    @ArchTest static final ArchRule methods_and = methods().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule methods_or = methods().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule methods_and_then_or = methods().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>").orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule methods_or_then_and = methods().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>").andShould().notBeAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_methods_and = noMethods().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule no_methods_or = noMethods().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>");
    @ArchTest static final ArchRule no_methods_and_then_or = noMethods().should().bePublic().andShould().haveNameMatching("[a-z]+|<init>").orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_methods_or_then_and = noMethods().should().bePublic().orShould().haveNameMatching("[a-z]+|<init>").andShould().notBeAnnotatedWith(Audited.class);

    @ArchTest static final ArchRule constructors_and = constructors().should().bePublic().andShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule constructors_or = constructors().should().bePublic().orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule constructors_and_then_or = constructors().should().bePublic().andShould().beAnnotatedWith(Audited.class).orShould().bePrivate();
    @ArchTest static final ArchRule constructors_or_then_and = constructors().should().bePublic().orShould().beAnnotatedWith(Audited.class).andShould().notBePublic();
    @ArchTest static final ArchRule no_constructors_and = noConstructors().should().bePublic().andShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_constructors_or = noConstructors().should().bePublic().orShould().beAnnotatedWith(Audited.class);
    @ArchTest static final ArchRule no_constructors_and_then_or = noConstructors().should().bePublic().andShould().beAnnotatedWith(Audited.class).orShould().bePrivate();
    @ArchTest static final ArchRule no_constructors_or_then_and = noConstructors().should().bePublic().orShould().beAnnotatedWith(Audited.class).andShould().notBePublic();
}
