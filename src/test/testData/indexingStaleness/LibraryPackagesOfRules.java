package com.example.rules;

import com.example.lib.LibraryAnchor;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@AnalyzeClasses(packagesOf = LibraryAnchor.class)
class LibraryPackagesOfRules {
    @ArchTest
    static final ArchRule scoped_interfaces = classes().should().beInterfaces();
}
