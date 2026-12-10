import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.lang.annotation.Documented;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ArchitectureRules {
    @ArchTest
    static final ArchRule legacy_must_not_be_Documented = classes()
            .that().resideInAPackage("..legacy..")
            .should().notBeMetaAnnotatedWith(Documented.class);
}
