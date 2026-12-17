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

/** Evidence case 2: @AnalyzeClasses as a meta-annotation. */
public class C02MetaTests {
    @Retention(RetentionPolicy.RUNTIME)
    @AnalyzeClasses(packages = "ev.target.a")
    public @interface ScopeA {
    }

    @Retention(RetentionPolicy.RUNTIME)
    @AnalyzeClasses(packages = "ev.target.b")
    public @interface ScopeB {
    }

    @Retention(RetentionPolicy.RUNTIME)
    @ScopeA
    public @interface ScopeAViaScopeA {
    }

    @Retention(RetentionPolicy.CLASS)
    @AnalyzeClasses(packages = "ev.target.a")
    public @interface ScopeAClassRetention {
    }

    @ScopeA
    public static class C02aMetaTest {
        @ArchTest
        static final ArchRule c02a_meta_rule = classes().should().beInterfaces();
    }

    @ScopeAViaScopeA
    public static class C02bMetaMetaTest {
        @ArchTest
        static final ArchRule c02b_meta_meta_rule = classes().should().beInterfaces();
    }

    @ScopeAClassRetention
    public static class C02cClassRetentionTest {
        @ArchTest
        static final ArchRule c02c_class_retention_rule = classes().should().beInterfaces();
    }

    @ScopeB
    @ScopeA
    public static class C02fTwoMetaAnnotationsTest {
        @ArchTest
        static final ArchRule c02f_rule = classes().should().beInterfaces();
    }

    @ScopeB
    @AnalyzeClasses(packages = "ev.target.a")
    public static class C02gMetaBeforeDirectTest {
        @ArchTest
        static final ArchRule c02g_rule = classes().should().beInterfaces();
    }
}
