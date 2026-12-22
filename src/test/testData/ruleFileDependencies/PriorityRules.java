package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.Priority;
import static com.example.helpers.PriorityHelpers.*;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class PriorityRules {
    @ArchTest
    static final ArchRule prioritized = priority(Priority.HIGH).classes().should().haveSimpleNameEndingWith("Service");
}
