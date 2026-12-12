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

/** Evidence case 3: rules in superclasses; case 6: an own @AnalyzeClasses against an inherited meta-annotation. */
public class C03InheritanceTests {
    public static class BaseRules {
        @ArchTest
        static final ArchRule c03_base_static = classes().should().beInterfaces();

        @ArchTest
        static final ArchRule c03_shadowed = classes().should().beInterfaces();
    }

    public static class MidRules extends BaseRules {
    }

    @AnalyzeClasses(packages = "ev.target.b")
    public static class C03aSubTest extends BaseRules {
        @ArchTest
        static final ArchRule c03_shadowed = classes().should().beEnums();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C03bSubViaMidTest extends MidRules {
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Inherited
    @AnalyzeClasses(packages = "ev.target.a")
    public @interface InheritedScopeA {
    }

    @InheritedScopeA
    public static class C03gInheritedMetaBase {
    }

    @AnalyzeClasses(packages = "ev.target.b")
    public static class C06aOwnScopeOverInheritedMetaTest extends C03gInheritedMetaBase {
        @ArchTest
        static final ArchRule c06a_own_rule = classes().should().beInterfaces();
    }
}
