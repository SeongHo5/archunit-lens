import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import java.lang.annotation.Documented;
import java.sql.SQLException;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// The targets are JDK classes that the rules do not import and that only an instanceof check or a class literal names.
// ArchUnit resolves their supertypes and annotations as those of every other class.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule app_must_not_depend_on_sql_exceptions = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().areAssignableTo(SQLException.class);

    @ArchTest
    static final ArchRule checks_must_only_depend_on_sql_exceptions = classes().that().haveSimpleNameEndingWith("Sql")
            .should().onlyDependOnClassesThat().areAssignableTo(SQLException.class);

    @ArchTest
    static final ArchRule checks_must_not_depend_on_other_classes = noClasses().that().haveSimpleNameEndingWith("Sql")
            .should().dependOnClassesThat().areNotAssignableTo(SQLException.class);

    @ArchTest
    static final ArchRule app_must_not_depend_on_deprecated_classes = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().areAnnotatedWith(Deprecated.class);

    @ArchTest
    static final ArchRule app_must_only_depend_on_classes_that_are_not_deprecated = classes().that().resideInAPackage("..app..")
            .should().onlyDependOnClassesThat().areNotAnnotatedWith(Deprecated.class);

    @ArchTest
    static final ArchRule app_must_not_depend_on_documented_classes = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().areMetaAnnotatedWith(Documented.class);

    @ArchTest
    static final ArchRule app_must_not_depend_on_illegal_arguments = noClasses().that().resideInAPackage("..app..")
            .should().dependOnClassesThat().areAssignableTo(IllegalArgumentException.class);
}
