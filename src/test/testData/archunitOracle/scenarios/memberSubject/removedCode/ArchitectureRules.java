import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.codeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

// Members of local and anonymous classes in code that a constant condition makes unreachable (#159). javac writes no
// class for a removed branch or operand, so no member of it exists; javac 25 still writes the class of an if or ?:
// branch (version-dependent.txt). A class in code that only the code generator skips is written by every javac, and so
// is one in a branch that the condition selects: those are the controls. Every method of a top-level class is public.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule code_units_are_public = codeUnits().should().bePublic();
    @ArchTest static final ArchRule fields_are_private = fields().should().bePrivate();
    @ArchTest static final ArchRule no_method_is_package_private = noMethods().should().bePackagePrivate();
}
