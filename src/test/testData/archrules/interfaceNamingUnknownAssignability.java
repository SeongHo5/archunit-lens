import com.example.shared.BasePort;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule ports_are_base_ports = classes().that().haveSimpleNameEndingWith("Port")
            .should().beInterfaces().andShould().beAssignableTo(BasePort.class);
    // The same rule with its conditions swapped, which the convention path parses.
    @ArchTest static final ArchRule ports_are_base_ports_twin = classes().that().haveSimpleNameEndingWith("Port")
            .should().beAssignableTo(BasePort.class).andShould().beInterfaces();
}
