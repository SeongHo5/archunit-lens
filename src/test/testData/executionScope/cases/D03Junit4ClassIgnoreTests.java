package ev.tests;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.junit.ArchUnitRunner;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.junit.runner.RunWith;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/** Evidence case D03: the c08 classes with the JUnit 4 runner. */
public class D03Junit4ClassIgnoreTests {
    @Retention(RetentionPolicy.RUNTIME)
    @Inherited
    @ArchIgnore
    public @interface Inherited4Skip {
    }

    @ArchIgnore
    public interface Ignored4Interface {
    }

    @Inherited4Skip
    public abstract static class Inherited4SkipBase {
    }

    @RunWith(ArchUnitRunner.class)
    @AnalyzeClasses(packages = "ev.target.a")
    public static class D03aImplementsIgnoredInterfaceTest implements Ignored4Interface {
        @ArchTest
        static final ArchRule d03a_own_rule = classes().should().beInterfaces();
    }

    @RunWith(ArchUnitRunner.class)
    @AnalyzeClasses(packages = "ev.target.a")
    public static class D03dExtendsInheritedSkipBaseTest extends Inherited4SkipBase {
        @ArchTest
        static final ArchRule d03d_own_rule = classes().should().beInterfaces();
    }

    public static class Library4ImplementsIgnoredInterface implements Ignored4Interface {
        @ArchTest
        static final ArchRule d03f_lib_rule = classes().should().beInterfaces();
    }

    public static class Library4ExtendsInheritedSkipBase extends Inherited4SkipBase {
        @ArchTest
        static final ArchRule d03g_lib_rule = classes().should().beInterfaces();
    }

    @RunWith(ArchUnitRunner.class)
    @AnalyzeClasses(packages = "ev.target.b")
    public static class D03fIncludesIgnoredLibrariesTest {
        @ArchTest
        static final ArchTests implementing = ArchTests.in(Library4ImplementsIgnoredInterface.class);

        @ArchTest
        static final ArchTests extending = ArchTests.in(Library4ExtendsInheritedSkipBase.class);

        @ArchTest
        static final ArchRule d03f_control_rule = classes().should().beInterfaces();
    }

    @RunWith(ArchUnitRunner.class)
    @AnalyzeClasses(packages = "ev.target.a")
    public static class D03ControlTest {
        @ArchTest
        static final ArchRule d03_control_rule = classes().should().beInterfaces();
    }
}
