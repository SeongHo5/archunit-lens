import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class InterfaceTargetRules {
    @ArchTest
    static final ArchRule named_interfaces = classes().that().haveSimpleNameEndingWith("Port")
            .should().beInterfaces().andShould().beAssignableTo(Target.class);
}
