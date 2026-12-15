package com.rules;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeJars;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(importOptions = {ImportOption.DoNotIncludeTests.class,
        DoNotIncludeJars.class,
        com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeArchives.class,
        ImportOption.DoNotIncludeGradleTestFixtures.class,
        ImportOption.DoNotIncludePackageInfos.class,
        ImportOption.OnlyIncludeTests.class,
        ImportOption.DoNotIncludeTests.class})
class ArchitectureRules {
    @ArchTest
    static final ArchRule scope_rule = classes().should().beInterfaces()
            .because("Import scope must be preserved.");
}
