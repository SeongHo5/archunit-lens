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

/** Evidence case 5: @ArchIgnore on a superclass and on an inclusion field. */
public class C05IgnoreTests {
    public static class NestedLibrary {
        @ArchTest
        static final ArchRule c05_nested_lib_rule = classes().should().beInterfaces();
    }

    @ArchIgnore
    public static class IgnoredBase {
        @ArchTest
        static final ArchRule c05_rule_in_ignored_base = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C05aTest extends IgnoredBase {
        @ArchIgnore
        @ArchTest
        static final ArchTests ignored_inclusion = ArchTests.in(NestedLibrary.class);

        @ArchTest
        static final ArchRule c05_control_rule = classes().should().beInterfaces();
    }
}
