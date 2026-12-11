import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ArchitectureRules {
    @ArchTest
    static final ArchRule Marker_classes_are_interfaces = classes()
            .that().areMetaAnnotatedWith("com.example.annotations.Marker")
            .should().beInterfaces();
}
