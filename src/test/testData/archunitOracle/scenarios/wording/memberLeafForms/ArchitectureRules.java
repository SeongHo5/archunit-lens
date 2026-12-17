import com.example.wording.members.Audited;
import com.example.wording.members.Traced;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

// Pins ArchUnit's rule description of member leaf forms that no other scenario uses (#180).
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule audited_methods_are_final = noMethods()
            .that().areAnnotatedWith(Audited.class)
            .should().notBeFinal();

    @ArchTest
    static final ArchRule no_package_private_methods = noMethods()
            .should().bePackagePrivate();

    @ArchTest
    static final ArchRule only_package_private_methods = noMethods()
            .should().notBePackagePrivate();

    @ArchTest
    static final ArchRule no_protected_methods = noMethods()
            .should().beProtected();

    @ArchTest
    static final ArchRule only_protected_methods = noMethods()
            .should().notBeProtected();

    @ArchTest
    static final ArchRule only_public_methods = noMethods()
            .should().notBePublic();

    @ArchTest
    static final ArchRule only_private_methods = noMethods()
            .should().notBePrivate();

    @ArchTest
    static final ArchRule no_static_fields = noFields()
            .should().beStatic();

    @ArchTest
    static final ArchRule only_static_methods = noMethods()
            .should().notBeStatic();

    @ArchTest
    static final ArchRule only_audited_methods = noMethods()
            .should().notBeAnnotatedWith(Audited.class);

    @ArchTest
    static final ArchRule no_method_named_open = noMethods()
            .should().haveName("open");

    @ArchTest
    static final ArchRule only_methods_named_open = noMethods()
            .should().notHaveName("open");

    @ArchTest
    static final ArchRule no_method_name_starting_with_se = noMethods()
            .should().haveNameMatching("se.*");

    @ArchTest
    static final ArchRule no_static_or_final_methods = noMethods()
            .should().beStatic().orShould().beFinal();

    @ArchTest
    static final ArchRule audited_or_traced_methods_are_not_private = noMethods()
            .that().areAnnotatedWith(Audited.class).or().areMetaAnnotatedWith(Audited.class)
            .should().bePrivate();

    @ArchTest
    static final ArchRule audited_and_traced_methods_are_not_public = noMethods()
            .that().areAnnotatedWith(Audited.class).and().areAnnotatedWith(Traced.class)
            .should().bePublic();
}
