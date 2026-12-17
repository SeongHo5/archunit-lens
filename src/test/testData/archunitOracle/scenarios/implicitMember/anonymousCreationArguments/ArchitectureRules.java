import com.example.app.Util;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// javac evaluates the arguments of new Base(args) { } in the code around the anonymous class, so the class
// around it holds the accesses in them, and the anonymous class does not.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_value_and_other = noClasses()
            .should().callMethod(Util.class, "value")
            .andShould().callMethod(Util.class, "other");

    @ArchTest
    static final ArchRule anonymous_classes_must_not_call_value_or_other = noClasses()
            .that().areAnonymousClasses()
            .should().callMethod(Util.class, "value")
            .orShould().callMethod(Util.class, "other");
}
