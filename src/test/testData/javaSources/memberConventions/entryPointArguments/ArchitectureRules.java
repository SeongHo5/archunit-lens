import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    static String dynamicPackage = "..util..";
    static String dynamicPackage() { return dynamicPackage; }

    @ArchTest static final ArchRule ordinary = constructors().that()
            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
    @ArchTest static final ArchRule dynamic = constructors(dynamicPackage).that()
            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
    @ArchTest static final ArchRule helper = constructors(dynamicPackage()).that()
            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
    @ArchTest static final ArchRule literal = constructors("..util..").that()
            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
}
