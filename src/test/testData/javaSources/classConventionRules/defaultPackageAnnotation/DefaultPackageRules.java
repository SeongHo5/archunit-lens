import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "")
class DefaultPackageRules {
    @ArchTest
    static final ArchRule orders_are_not_marked = classes().that().haveSimpleNameEndingWith("Order")
            .should().notBeAnnotatedWith(DefaultMarker.class);
}
