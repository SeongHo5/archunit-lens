import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule consecutive = classes().that()
            .resideInAPackage("..service..").haveSimpleNameNotEndingWith("Never")
            .should().beEnums();
    @ArchTest static final ArchRule dangling_that = classes().that().should().beEnums();
    @ArchTest static final ArchRule dangling_and = classes().that()
            .resideInAPackage("..service..").and().should().beEnums();
    @ArchTest static final ArchRule dangling_or = classes().that()
            .resideInAPackage("..service..").or().should().beEnums();
}
