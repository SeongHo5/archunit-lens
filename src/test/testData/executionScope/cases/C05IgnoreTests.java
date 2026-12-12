package ev.tests;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/** Evidence case 5: @ArchIgnore on members, test classes, inclusion fields, included classes, and a superclass. */
public class C05IgnoreTests {
    @ArchIgnore
    @Retention(RetentionPolicy.RUNTIME)
    public @interface SkipRule {
    }

    public static class PlainLibrary {
        @ArchTest
        static final ArchRule c05_plain_lib_rule = classes().should().beInterfaces();

        @ArchIgnore
        @ArchTest
        static final ArchRule c05_ignored_rule_in_lib = classes().should().beInterfaces();

        @ArchIgnore
        @ArchTest
        static final ArchTests c05_ignored_nested_inclusion = ArchTests.in(NestedLibrary.class);
    }

    public static class NestedLibrary {
        @ArchTest
        static final ArchRule c05_nested_lib_rule = classes().should().beInterfaces();
    }

    @ArchIgnore
    public static class IgnoredLibrary {
        @ArchTest
        static final ArchRule c05_rule_in_ignored_lib = classes().should().beInterfaces();
    }

    @SkipRule
    public static class MetaIgnoredLibrary {
        @ArchTest
        static final ArchRule c05_rule_in_meta_ignored_lib = classes().should().beInterfaces();
    }

    @ArchIgnore
    public abstract static class IgnoredBase {
        @ArchTest
        static final ArchRule c05_rule_in_ignored_base = classes().should().beInterfaces();

        @ArchIgnore
        @ArchTest
        static final ArchRule c05_ignored_rule_in_base = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C05aTest extends IgnoredBase {
        @ArchTest
        static final ArchTests plain = ArchTests.in(PlainLibrary.class);

        @ArchIgnore
        @ArchTest
        static final ArchTests ignored_inclusion = ArchTests.in(NestedLibrary.class);

        @ArchTest
        static final ArchTests ignored_library = ArchTests.in(IgnoredLibrary.class);

        @ArchTest
        static final ArchTests meta_ignored_library = ArchTests.in(MetaIgnoredLibrary.class);

        @SkipRule
        @ArchTest
        static final ArchRule c05_meta_ignored_rule = classes().should().beInterfaces();

        @ArchTest
        static final ArchRule c05_control_rule = classes().should().beInterfaces();
    }

    @ArchIgnore
    @AnalyzeClasses(packages = "ev.target.a")
    public static class C05bIgnoredRunnableTest {
        @ArchTest
        static final ArchRule c05b_rule_in_ignored_runnable = classes().should().beInterfaces();
    }

    public static class PartlyIgnoredLibrary {
        @ArchTest
        static final ArchRule c05_partly_ignored_rule = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C05cIncludesTest {
        @ArchTest
        static final ArchTests library = ArchTests.in(PartlyIgnoredLibrary.class);
    }

    @AnalyzeClasses(packages = "ev.target.b")
    public static class C05dIgnoredInclusionTest {
        @ArchIgnore
        @ArchTest
        static final ArchTests library = ArchTests.in(PartlyIgnoredLibrary.class);

        @ArchTest
        static final ArchRule c05d_control_rule = classes().should().beInterfaces();
    }
}
