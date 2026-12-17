package ev.tests;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/** Evidence case 9: rules run by test classes whose @AnalyzeClasses names no package (C09aEmptyPackagesTest, C09bEmptyPackagesTest). */
public class C09EmptyPackagesRules {
    public abstract static class InheritedRules {
        @ArchTest
        static final ArchRule c09_inherited_rule = classes().should().beInterfaces();
    }

    public static class IncludedRules {
        @ArchTest
        static final ArchRule c09_included_rule = classes().should().beInterfaces();
    }
}
