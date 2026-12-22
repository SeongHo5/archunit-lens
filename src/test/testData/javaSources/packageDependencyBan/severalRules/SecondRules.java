import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class SecondRules {
    @ArchTest
    static final ArchRule order_should_not_depend_on_persistence =
            noClasses().that().resideInAPackage("..order..")
                    .should().dependOnClassesThat().resideInAPackage("..persistence..");
}
