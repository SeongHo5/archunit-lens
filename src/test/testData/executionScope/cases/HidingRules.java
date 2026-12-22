package ev.tests;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

public interface HidingRules {
    @ArchTest
    ArchRule hidden_rule = classes().should().beInterfaces();

    @ArchTest
    ArchRule visible_rule = classes().should().beEnums();

    @AnalyzeClasses(packages = "ev.target.a")
    class HidingTest extends ev.lib.CompiledMid implements HidingRules {
    }

    @AnalyzeClasses(packages = "ev.target.b")
    class InterfaceOnlyTest implements HidingRules {
    }
}
