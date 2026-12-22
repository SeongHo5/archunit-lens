package ev.base;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

public class SharedBaseRules {
    @ArchTest
    static final ArchRule shared_base_rule = classes().should().beInterfaces();
}
