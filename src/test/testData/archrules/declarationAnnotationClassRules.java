import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule no_source_only = noClasses().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(com.example.decl.SourceOnly.class);
    @ArchTest static final ArchRule no_runtime_kept = noClasses().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(com.example.decl.RuntimeKept.class);
    @ArchTest static final ArchRule no_foo = noClasses().that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(com.example.decl.Foo.class);
    @ArchTest static final ArchRule source_only_selected = classes().that()
            .areAnnotatedWith(com.example.decl.SourceOnly.class).should().haveSimpleNameEndingWith("Zzz");
    @ArchTest static final ArchRule runtime_kept_selected = classes().that()
            .areAnnotatedWith(com.example.decl.RuntimeKept.class).should().haveSimpleNameEndingWith("Zzz");
}
