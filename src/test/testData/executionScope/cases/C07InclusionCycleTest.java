package ev.tests;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.junit.runner.RunWith;
import com.tngtech.archunit.junit.ArchUnitRunner;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/** Evidence case 7: an inclusion cycle. */
@AnalyzeClasses(packages = "ev.target.a")
public class C07InclusionCycleTest {
    @ArchTest
    static final ArchTests cycle = ArchTests.in(CycleA.class);

    @ArchTest
    static final ArchRule c07_control = classes().should().beInterfaces();

    public static class CycleA {
        @ArchTest
        static final ArchTests next = ArchTests.in(CycleB.class);

        @ArchTest
        static final ArchRule c07_rule_in_cycle_a = classes().should().beInterfaces();
    }

    public static class CycleB {
        @ArchTest
        static final ArchTests back = ArchTests.in(CycleA.class);
    }
}
