import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Dependencies on local and anonymous classes, whose binary names javac numbers. ArchUnit Lens withholds the verdict on
// them unless the target leaf excludes them (known differences).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    // A local class keeps its simple name; an anonymous class and an enum constant body have an empty one.
    @ArchTest
    static final ArchRule app_must_not_depend_on_implementations = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Impl");

    @ArchTest
    static final ArchRule app_must_not_depend_on_tasks = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().areAssignableTo(Runnable.class);
}
