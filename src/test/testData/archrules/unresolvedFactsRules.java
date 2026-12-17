import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule require_marker = classes().that().resideInAPackage("..svcx..")
            .should().beAnnotatedWith(com.example.shared.Marker.class);
    @ArchTest static final ArchRule forbid_marker = classes().that().resideInAPackage("..svcy..")
            .should().notBeAnnotatedWith(com.example.shared.Marker.class);
    @ArchTest static final ArchRule require_tags = classes().that().resideInAPackage("..repeat..")
            .should().beAnnotatedWith(com.example.shared.Tags.class);
    @ArchTest static final ArchRule assignable_to_base = classes().that().resideInAPackage("..assign..")
            .should().beAssignableTo(com.example.shared.Base.class);
    @ArchTest static final ArchRule ports_are_base_ports = classes().that().haveSimpleNameEndingWith("Port")
            .should().beInterfaces().andShould().beAssignableTo(com.example.shared.BasePort.class);
    @ArchTest static final ArchRule base_methods_static = methods().that()
            .areDeclaredInClassesThat().areAssignableTo(com.example.shared.Base.class).should().beStatic();
    @ArchTest static final ArchRule api_methods_static = methods().that()
            .areDeclaredInClassesThat().implement(com.example.shared.Api.class).should().beStatic();
}
