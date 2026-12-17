import com.example.access.Point;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Point_x = noClasses().should().callMethod(Point.class, "x");

    @ArchTest
    static final ArchRule no_Point_constructor = noClasses().should().callConstructor(Point.class, int.class, int.class);
}
