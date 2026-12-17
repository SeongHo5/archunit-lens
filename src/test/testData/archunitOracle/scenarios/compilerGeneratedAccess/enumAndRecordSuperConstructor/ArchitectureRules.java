import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// The constructor of an enum calls Enum.<init>(String, int), and the canonical constructor of a record calls
// Record.<init>(), unless it delegates with this(...).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Enum_constructor = noClasses().should().callConstructor(Enum.class, String.class, int.class);

    @ArchTest
    static final ArchRule no_Record_constructor = noClasses().should().callConstructor(Record.class);
}
