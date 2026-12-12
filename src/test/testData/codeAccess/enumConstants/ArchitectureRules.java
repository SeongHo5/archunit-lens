import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.example.enums.Level;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_DEBUG = noClasses().should().accessField(Level.class, "DEBUG");
    @ArchTest static final ArchRule no_SECONDS = noClasses().should().accessField(java.util.concurrent.TimeUnit.class, "SECONDS");
    @ArchTest static final ArchRule no_MAX_VALUE = noClasses().should().accessField(Integer.class, "MAX_VALUE");
    @ArchTest static final ArchRule no_LIMIT = noClasses().should().accessField(Level.class, "LIMIT");
    @ArchTest static final ArchRule no_LABEL = noClasses().should().accessField(Level.class, "LABEL");
    @ArchTest static final ArchRule no_counter = noClasses().should().accessField(Level.class, "counter");
}
