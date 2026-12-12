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

/** Unknown scope in a union, and the JUnit 4 runner that does not collect interface rules. */
public class C06UnionTests {
    public static class UnionBase {
        @ArchTest
        static final ArchRule c06_union_with_unknown = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class KnownScopeTest extends UnionBase {
    }

    @AnalyzeClasses(packages = "ev.target.b", importOptions = String.class)
    public static class UnknownScopeTest extends UnionBase {
    }

    public interface InterfaceRules {
        @ArchTest
        ArchRule d_interface_rule = classes().should().beInterfaces();
    }

    @RunWith(ArchUnitRunner.class)
    @AnalyzeClasses(packages = "ev.target.b")
    public static class D01Junit4Test implements InterfaceRules {
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C03jJunit5Test implements InterfaceRules {
    }
}
