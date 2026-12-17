package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// Every top-level class is one form of suppression; each rule names a package identifier that ArchUnit rejects.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintUnsuppressed {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@SuppressWarnings("ArchUnitLensRuleLint")
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintClassAnnotation {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintFieldAnnotation {
    @SuppressWarnings("ArchUnitLensRuleLint")
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintFieldAnnotationArray {
    @SuppressWarnings({"unchecked", "ArchUnitLensRuleLint"})
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintFieldComment {
    //noinspection ArchUnitLensRuleLint
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintFieldDocTag {
    /** @noinspection ArchUnitLensRuleLint */
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

//noinspection ArchUnitLensRuleLint
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintClassComment {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@SuppressWarnings("ALL")
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintAll {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@SuppressWarnings("ArchUnitLens")
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class LintMainId {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}
