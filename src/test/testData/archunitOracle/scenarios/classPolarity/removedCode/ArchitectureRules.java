import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Local and anonymous classes in code that a constant condition makes unreachable (#159). javac writes no class for a
// removed branch or operand; javac 25 still writes the class of an if or ?: branch (version-dependent.txt). A class in
// code that only the code generator skips is written by every javac, and so is one in a branch that the condition
// selects: those are the controls.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule classes_are_top_level = classes().should().beTopLevelClasses();
    @ArchTest static final ArchRule no_nested_class = noClasses().should().beNestedClasses();
    @ArchTest static final ArchRule no_anonymous_or_local_class = noClasses().should().beAnonymousClasses().orShould().beLocalClasses();
    @ArchTest static final ArchRule classes_are_public_or_interfaces = classes().should().bePublic().orShould().beInterfaces();
}
