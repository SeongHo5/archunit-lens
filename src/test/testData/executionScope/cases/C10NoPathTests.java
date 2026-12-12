package ev.tests;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Evidence case 10: rule classes that no class with @AnalyzeClasses runs. */
public class C10NoPathTests {
    public static class C10Unreferenced {
        @ArchTest
        static final ArchRule c10_unreferenced_rule = classes().should().beInterfaces();

        @ArchTest
        static final ArchRule c10_unreferenced_suffix = classes().that().resideInAPackage("ev.target..")
                .should().haveSimpleNameEndingWith("Service");

        @ArchTest
        static final ArchRule c10_unreferenced_dependency = noClasses().that().resideInAPackage("ev.target..")
                .should().dependOnClassesThat().resideInAPackage("ev.support");
    }

    public abstract static class C10AbstractBase {
        @ArchTest
        static final ArchRule c10_abstract_base_rule = classes().should().beInterfaces();
    }

    public static class C10IncludedLibrary {
        @ArchTest
        static final ArchRule c10_included_rule = classes().should().beInterfaces();
    }

    public static class C10UnrunIncluder {
        @ArchTest
        static final ArchTests library = ArchTests.in(C10IncludedLibrary.class);
    }

    public static class C10CycleOne {
        @ArchTest
        static final ArchTests next = ArchTests.in(C10CycleTwo.class);

        @ArchTest
        static final ArchRule c10_cycle_rule = classes().should().beInterfaces();
    }

    public static class C10CycleTwo {
        @ArchTest
        static final ArchTests back = ArchTests.in(C10CycleOne.class);
    }

    @AnalyzeClasses(packages = "ev.target.a")
    public static class C10ControlTest {
        @ArchTest
        static final ArchRule c10_control_rule = classes().should().beInterfaces();

        @ArchTest
        static final ArchRule c10_control_suffix = classes().that().resideInAPackage("ev.target..")
                .should().haveSimpleNameEndingWith("Controller");

        @ArchTest
        static final ArchRule c10_control_dependency = noClasses().that().resideInAPackage("ev.target..")
                .should().dependOnClassesThat().resideInAPackage("ev.other");
    }
}
