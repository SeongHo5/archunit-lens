import com.example.annotations.Audited;
import com.example.annotations.Internal;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

@AnalyzeClasses(packages = "")
class ArchitectureRules {
    @ArchTest
    static final ArchRule methods_must_not_be_Internal = methods()
            .should().notBeMetaAnnotatedWith(Internal.class);

    @ArchTest
    static final ArchRule service_methods_must_not_be_Internal = methods()
            .that().areDeclaredInClassesThat().resideInAPackage("..service..")
            .should().notBeMetaAnnotatedWith(Internal.class);

    @ArchTest
    static final ArchRule audited_methods_must_not_be_Internal = methods()
            .that().areMetaAnnotatedWith(Audited.class)
            .should().notBeMetaAnnotatedWith(Internal.class);

    @ArchTest
    static final ArchRule class_methods_must_be_static_and_not_Internal = methods()
            .that().areDeclaredInClassesThat().areNotInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class)
            .andShould().beStatic();

    @ArchTest
    static final ArchRule enum_methods_must_not_be_Internal = methods()
            .that().areDeclaredInClassesThat().areEnums()
            .should().notBeMetaAnnotatedWith("com.example.annotations.Internal");
}
