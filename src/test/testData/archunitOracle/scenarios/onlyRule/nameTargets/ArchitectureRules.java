import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// Targets that the full name of the class decides, among them local and anonymous classes, whose names hold a number.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_only_depend_on_names_of_app = classes().that().resideInAPackage("..app..")
            .should().onlyDependOnClassesThat().haveNameMatching("(\\[L)?com\\.example\\.app\\..*|java\\..*");

    @ArchTest
    static final ArchRule app_must_only_access_names_of_app = classes().that().resideInAPackage("..app..")
            .should().onlyAccessClassesThat().haveNameMatching("com\\.example\\.app\\..*|java\\..*");

    @ArchTest
    static final ArchRule app_must_not_depend_on_repositories = classes().that().resideInAPackage("..app..")
            .should().onlyDependOnClassesThat().haveNameNotMatching(".*Repository");

    @ArchTest
    static final ArchRule app_must_not_depend_on_OldRepository = classes().that().resideInAPackage("..app..")
            .should().onlyDependOnClassesThat().doNotHaveFullyQualifiedName("com.example.infra.OldRepository");
}
