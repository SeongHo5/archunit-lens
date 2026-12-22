import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    static String dynamicPackage = "..util..";
    @ArchTest static final ArchRule dynamic = methods().that()
            .areDeclaredInClassesThat().resideInAPackage(dynamicPackage)
            .should().beStatic();
}
