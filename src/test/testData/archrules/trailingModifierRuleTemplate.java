import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

class ArchitectureRules {
    private static final String REASON = "constant reason";
    private static String mutableReason = "mutable reason";

    @ArchTest
    static final ArchRule rule = RULE_INITIALIZER;

    private static String reasonHelper() {
        return "helper reason";
    }

    private static String descriptionHelper() {
        return "helper description";
    }

    private static boolean emptyShouldAllowed() {
        return true;
    }

    private static Object customCondition() {
        return null;
    }
}
