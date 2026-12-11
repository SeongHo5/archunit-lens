import com.example.annotations.Internal;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ArchitectureRules {
    @ArchTest
    static final ArchRule interfaces_must_not_be_Internal = classes()
            .that().areInterfaces()
            .should().notBeMetaAnnotatedWith(Internal.class);
}
