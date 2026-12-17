package com.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.allowed.domain.ScopeAnchor;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// `classes` is not an @AnalyzeClasses attribute of the ArchUnit 1.4.1 reference version (issue #145 records it as added
// in 1.5.0). The fixture guards that an attribute outside the supported set makes the import scope unknown.
@AnalyzeClasses(classes = ScopeAnchor.class)
class ArchitectureRules {
    static final String ROOT = "com.allowed";
    static String MUTABLE = "com.allowed";

    @ArchTest
    static final ArchRule scope_rule = classes().should().beInterfaces()
            .because("Import scope must be preserved.");
}
