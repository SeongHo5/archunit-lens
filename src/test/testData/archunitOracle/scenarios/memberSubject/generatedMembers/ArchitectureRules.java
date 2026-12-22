import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.members;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noConstructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

// Members that javac writes without a source element of their own, each the only member of its class that violates one of
// the rules (#159). ArchUnit Lens does not synthesize them, so the differences are listed in known-differences.txt. The
// classes WithLambda and Service are controls: ArchUnit does not import the method that javac writes for a lambda, and a
// class reads a private field of its nest mate without an accessor.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule fields_are_private = fields().should().bePrivate();
    @ArchTest static final ArchRule fields_are_public = fields().should().bePublic();
    @ArchTest static final ArchRule no_final_field = noFields().should().beFinal();
    @ArchTest static final ArchRule members_are_public = members().should().bePublic();
    @ArchTest static final ArchRule methods_are_public = methods().should().bePublic();
    @ArchTest static final ArchRule no_private_method = noMethods().should().bePrivate();
    @ArchTest static final ArchRule methods_are_final = methods().should().beFinal();
    @ArchTest static final ArchRule methods_return_text = methods().should().haveRawReturnType(String.class);
    @ArchTest static final ArchRule no_private_constructor = noConstructors().should().bePrivate();
    @ArchTest static final ArchRule code_units_are_public = codeUnits().should().bePublic();
}
