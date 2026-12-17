package com.rules;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packages = "com.allowed", importOptions = {ImportOption.DoNotIncludeTests.class, OwnImportOption.class})
class ArchitectureRules {
    @ArchTest
    static final ArchRule scope_rule = classes().should().beInterfaces()
            .because("Import scope must be preserved.");
}

class OwnImportOption implements ImportOption {
}
