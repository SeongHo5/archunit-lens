import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

class ArchitectureRules {
    private static final String[] ORDER_PACKAGES = {"..util..", "..service.*"};

    @ArchTest
    static final ArchRule order_package_types_should_be_interfaces =
            classes().that().resideInAnyPackage(ORDER_PACKAGES)
                    .should().beInterfaces();
}
