import com.example.annotations.FieldAndTypeUse;
import com.example.annotations.TypeUseOnly;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_TypeUseOnly_fields = noFields()
            .should().beAnnotatedWith(TypeUseOnly.class);

    @ArchTest
    static final ArchRule no_TypeUseOnly_methods = noMethods()
            .should().beAnnotatedWith(TypeUseOnly.class);

    @ArchTest
    static final ArchRule no_FieldAndTypeUse_fields = noFields()
            .should().beAnnotatedWith(FieldAndTypeUse.class);

    @ArchTest
    static final ArchRule domain_must_not_be_TypeUseOnly = noClasses()
            .that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(TypeUseOnly.class);
}
