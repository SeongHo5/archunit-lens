package ev.tests;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/** Evidence case 8: class-level @ArchIgnore found through interfaces and @Inherited annotations. */
public class C08ClassIgnoreTests {
    @ArchIgnore
    @Retention(RetentionPolicy.RUNTIME)
    public @interface SkipRule {
    }

    @ArchIgnore
    @Inherited
    @Retention(RetentionPolicy.RUNTIME)
    public @interface InheritedSkip {
    }

    @ArchIgnore
    public interface IgnoredInterfaceRules {
        @ArchTest
        ArchRule c08_rule_in_ignored_interface = classes().should().beInterfaces();
    }

    public interface ExtendsIgnoredInterface extends IgnoredInterfaceRules {
    }

    @SkipRule
    public interface MetaIgnoredInterface {
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C08aImplementsIgnoredInterfaceTest implements IgnoredInterfaceRules {
        @ArchTest
        static final ArchRule c08a_own_rule = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C08bImplementsSubinterfaceTest implements ExtendsIgnoredInterface {
        @ArchTest
        static final ArchRule c08b_own_rule = classes().should().beInterfaces();
    }

    public abstract static class BaseImplementsIgnoredInterface implements IgnoredInterfaceRules {
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C08cSuperclassImplementsIgnoredInterfaceTest extends BaseImplementsIgnoredInterface {
        @ArchTest
        static final ArchRule c08c_own_rule = classes().should().beInterfaces();
    }

    @InheritedSkip
    public abstract static class InheritedSkipBase {
        @ArchTest
        static final ArchRule c08d_rule_in_inherited_skip_base = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C08dExtendsInheritedSkipBaseTest extends InheritedSkipBase {
        @ArchTest
        static final ArchRule c08d_own_rule = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C08eImplementsMetaIgnoredInterfaceTest implements MetaIgnoredInterface {
        @ArchTest
        static final ArchRule c08e_own_rule = classes().should().beInterfaces();
    }

    public static class LibraryImplementsIgnoredInterface implements ExtendsIgnoredInterface {
        @ArchTest
        static final ArchRule c08f_lib_rule = classes().should().beInterfaces();
    }

    public static class LibraryExtendsInheritedSkipBase extends InheritedSkipBase {
        @ArchTest
        static final ArchRule c08g_lib_rule = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.b")
    public static class C08fIncludesIgnoredLibrariesTest {
        @ArchTest
        static final ArchTests implementing = ArchTests.in(LibraryImplementsIgnoredInterface.class);

        @ArchTest
        static final ArchTests extending = ArchTests.in(LibraryExtendsInheritedSkipBase.class);

        @ArchTest
        static final ArchRule c08f_control_rule = classes().should().beInterfaces();
    }
}
