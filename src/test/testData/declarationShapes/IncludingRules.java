package com.example.rules;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;

// Mentions ArchTests but never the rule type, so the file prefilter must not require it.
class IncludingRules {
    @ArchTest
    static final ArchTests included = ArchTests.in(LibraryRules.class);
}
