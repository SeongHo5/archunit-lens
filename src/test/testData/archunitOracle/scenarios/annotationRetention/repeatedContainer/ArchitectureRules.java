import com.example.annotations.Foo;
import com.example.annotations.Foos;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule domain_must_not_be_Foo = noClasses()
            .that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(Foo.class);

    @ArchTest
    static final ArchRule domain_must_not_be_Foos = noClasses()
            .that().resideInAPackage("..domain..")
            .should().beAnnotatedWith(Foos.class);
}
