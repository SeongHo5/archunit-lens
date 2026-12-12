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

/** Evidence case 4: rule classes included through ArchTests.in. */
public class C04InclusionTests {
    public static class Library {
        @ArchTest
        static final ArchRule c04_lib_static = classes().should().beInterfaces();
    }

    public static class OuterLibrary {
        @ArchTest
        static final ArchRule c04_outer_lib_rule = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C04aAnnotatedLibraryTest {
        @ArchTest
        static final ArchRule c04a_annotated_lib_rule = classes().should().beInterfaces();
    }

    @AnalyzeClasses(packages = "ev.target.b")
    public static class C04bIncludingTest {
        @ArchTest
        static final ArchTests library = ArchTests.in(Library.class);

        @ArchTest
        static final ArchTests outer = ArchTests.in(OuterLibrary.class);

        @ArchTest
        static final ArchTests annotated = ArchTests.in(C04aAnnotatedLibraryTest.class);
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C04cOtherIncludingTest {
        @ArchTest
        static final ArchTests library = ArchTests.in(Library.class);
    }
}
