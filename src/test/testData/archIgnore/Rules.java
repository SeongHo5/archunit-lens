import com.tngtech.archunit.junit.ArchIgnore;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class FieldRules {
    @ArchIgnore(reason = "disabled field")
    @ArchTest static final ArchRule ignored_field = classes().that()
            .resideInAPackage("..ignoredfield..").should().beInterfaces();
    @ArchTest static final ArchRule active_sibling = classes().that()
            .resideInAPackage("..active..").should().beInterfaces();
}

@ArchIgnore(reason = "disabled class")
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class IgnoredClassRules {
    @ArchTest static final ArchRule ignored_class = classes().that()
            .resideInAPackage("..ignoredclass..").should().beInterfaces();

    @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") static class IndependentNestedRules {
        @ArchTest static final ArchRule active_nested = classes().that()
                .resideInAPackage("..nested..").should().beInterfaces();
    }
}

class NestedRules {
    @com.tngtech.archunit.junit.ArchIgnore
    @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") static class IgnoredNestedRules {
        @ArchTest static final ArchRule ignored_nested = classes().should().beInterfaces();
    }
}

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class FullyQualifiedRules {
    @com.tngtech.archunit.junit.ArchIgnore
    @ArchTest static final ArchRule ignored_qualified_field = classes().should().beInterfaces();
}
