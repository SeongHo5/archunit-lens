package com.example.rules;

// The fixture directories do not match the package, so the import resolves the included class.
import com.example.rules.LibraryRules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.syntax.elements.ClassesShouldConjunction;
import com.tngtech.archunit.library.GeneralCodingRules;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class SeveralShapesRules {
    @ArchTest
    ArchTests instance_library = ArchTests.in(LibraryRules.class);

    @ArchTest
    String instance_string;

    @ArchTest
    ArchRule instance_reference = GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

    @ArchTest
    ClassesShouldConjunction instance_wrapped_subtype = (ClassesShouldConjunction) classes().should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static ArchRule mutable_without_initializer;

    @ArchTest
    static final ClassesShouldConjunction subtype_reference = SUBTYPE_RULE;

    private static final ClassesShouldConjunction SUBTYPE_RULE = null;
}
