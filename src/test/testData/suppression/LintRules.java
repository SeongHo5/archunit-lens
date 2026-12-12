package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

// Every top-level class is one form of suppression; each rule names a package identifier that ArchUnit rejects.
class LintUnsuppressed {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@SuppressWarnings("ArchUnitLensRuleLint")
class LintClassAnnotation {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

class LintFieldAnnotation {
    @SuppressWarnings("ArchUnitLensRuleLint")
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

class LintFieldAnnotationArray {
    @SuppressWarnings({"unchecked", "ArchUnitLensRuleLint"})
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

class LintFieldComment {
    //noinspection ArchUnitLensRuleLint
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

class LintFieldDocTag {
    /** @noinspection ArchUnitLensRuleLint */
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

//noinspection ArchUnitLensRuleLint
class LintClassComment {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@SuppressWarnings("ALL")
class LintAll {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}

@SuppressWarnings("ArchUnitLens")
class LintMainId {
    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("com...bad").should().bePublic();
}
