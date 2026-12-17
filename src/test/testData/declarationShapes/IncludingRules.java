package com.example.rules;

// The fixture directories do not match the package, so the import resolves the included class.
import com.example.rules.LibraryRules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;

// Mentions ArchTests but never the rule type, so the file prefilter must not require it.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class IncludingRules {
    @ArchTest
    static final ArchTests included = ArchTests.in(LibraryRules.class);

    @ArchTest
    static final ArchTests unresolved = ArchTests.in(MissingRules.class);
}
