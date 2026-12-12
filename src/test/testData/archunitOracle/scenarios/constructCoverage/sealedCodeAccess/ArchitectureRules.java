import com.example.access.Circle;
import com.example.access.Shape;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule no_Shape_area = noClasses().should().callMethod(Shape.class, "area");

    @ArchTest
    static final ArchRule no_Circle_area = noClasses().should().callMethod(Circle.class, "area");
}
