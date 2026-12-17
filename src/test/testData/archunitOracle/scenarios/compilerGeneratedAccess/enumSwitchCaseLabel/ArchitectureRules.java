import com.example.model.Color;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// javac compiles a case label of an enum switch into a read of the constant in the synthetic switch map class
// (ColorSwitch$1). ArchUnit Lens does not evaluate case labels (#139), so it is silent for that class.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_read_RED = noClasses()
            .that().resideInAPackage("..app..")
            .should().accessField(Color.class, "RED");
}
