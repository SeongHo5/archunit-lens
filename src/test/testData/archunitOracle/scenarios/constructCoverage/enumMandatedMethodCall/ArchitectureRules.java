import com.example.access.Level;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Level_values = noClasses().should().callMethod(Level.class, "values");

    @ArchTest
    static final ArchRule no_Level_valueOf = noClasses().should().callMethod(Level.class, "valueOf", String.class);
}
