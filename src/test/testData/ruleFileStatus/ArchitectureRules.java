import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule live_rule =
            classes().that().resideInAPackage("..service..")
                    .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule invalid_arity = constructors("..util..").that()
            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();

    @ArchTest
    static final ArchRule unsupported_argument_first_call =
            noClasses().that().resideInAPackage("shop...service")
                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

    @ArchTest
    static final ArchRule unsupported_argument_later_call =
            noClasses().that().resideInAnyPackage("..service..")
                    .should().dependOnClassesThat().resideInAnyPackage("..infrastructure..", "shop.[infrastructure]");

    @ArchTest
    static final ArchRule unresolved_symbol = noClasses().that()
            .resideInAPackage("..domain..")
            .should().beAnnotatedWith(com.example.missing.Forbidden.class);

    @ArchTest
    static final ArchRule dynamic_second_call =
            noClasses().that().resideInAPackage("..service..")
                    .should().dependOnClassesThat().resideInAPackage(INFRA);

    @ArchTest
    static final ArchRule invalid_identifier_second_call =
            noClasses().that().resideInAPackage("..service..")
                    .should().dependOnClassesThat().resideInAPackage("infra...structure");

    @ArchTest
    static final ArchRule duplicate_name_unresolved = classes().that()
            .areAnnotatedWith(com.example.Resolved.class).or().areAnnotatedWith(com.example.missing.Missing.class)
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule incomplete_chain = classes().because("x").as("y");

    private static String INFRA = "..infrastructure..";

    static final ArchRule not_annotated =
            noClasses().that().resideInAPackage("shop...service")
                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
}
