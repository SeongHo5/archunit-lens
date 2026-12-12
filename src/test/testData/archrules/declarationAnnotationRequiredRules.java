import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule require_source_only = classes().that().resideInAPackage("..required..")
            .should().beAnnotatedWith(com.example.decl.SourceOnly.class);
    @ArchTest static final ArchRule require_runtime_kept = classes().that().resideInAPackage("..required..")
            .should().beAnnotatedWith(com.example.decl.RuntimeKept.class);
    @ArchTest static final ArchRule forbid_source_only = classes().that().resideInAPackage("..required..")
            .should().notBeAnnotatedWith(com.example.decl.SourceOnly.class);
    @ArchTest static final ArchRule forbid_runtime_kept = classes().that().resideInAPackage("..required..")
            .should().notBeAnnotatedWith(com.example.decl.RuntimeKept.class);
}
