package com.example.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

public class Outer {
    @AnalyzeClasses(packages = "")
    public static class Inner {
        @ArchTest
        static final ArchRule nested_rule = classes().should().beEnums();
    }
}
