import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule anon_are_not_enums = classes()
            .that().resideInAPackage("..anon..")
            .should().notBeEnums();

    @ArchTest
    static final ArchRule anon_are_final = classes()
            .that().resideInAPackage("..anon..")
            .should().haveModifier(JavaModifier.FINAL);

    @ArchTest
    static final ArchRule anon_are_not_final = classes()
            .that().resideInAPackage("..anon..")
            .should().notHaveModifier(JavaModifier.FINAL);

    @ArchTest
    static final ArchRule anon_non_enums_end_with_Holder = classes()
            .that().resideInAPackage("..anon..").and().areNotEnums()
            .should().haveSimpleNameEndingWith("Holder");

    @ArchTest
    static final ArchRule anon_enums_end_with_Mode = classes()
            .that().areEnums().and().resideInAPackage("..anon..")
            .should().haveSimpleNameEndingWith("Mode");
}
