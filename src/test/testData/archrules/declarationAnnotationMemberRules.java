import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_source_only_fields = noFields().should()
            .beAnnotatedWith(com.example.decl.SourceOnly.class);
    @ArchTest static final ArchRule no_runtime_kept_fields = noFields().should()
            .beAnnotatedWith(com.example.decl.RuntimeKept.class);
    @ArchTest static final ArchRule no_type_use_only_fields = noFields().should()
            .beAnnotatedWith(com.example.decl.TypeUseOnly.class);
    @ArchTest static final ArchRule no_field_and_type_use_fields = noFields().should()
            .beAnnotatedWith(com.example.decl.FieldAndTypeUse.class);
    @ArchTest static final ArchRule no_source_only_methods = noMethods().should()
            .beAnnotatedWith(com.example.decl.SourceOnly.class);
    @ArchTest static final ArchRule no_runtime_kept_methods = noMethods().should()
            .beAnnotatedWith(com.example.decl.RuntimeKept.class);
    @ArchTest static final ArchRule no_type_use_only_methods = noMethods().should()
            .beAnnotatedWith(com.example.decl.TypeUseOnly.class);
    @ArchTest static final ArchRule no_declaration_and_type_use_methods = noMethods().should()
            .beAnnotatedWith(com.example.decl.DeclarationAndTypeUse.class);
}
