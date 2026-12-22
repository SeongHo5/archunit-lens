package com.example.rules;

import com.tngtech.archunit.junit.ArchTag;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.library.Architectures;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class OnionRules {
    @ArchTest @ArchTag("onion") @Deprecated
    private static final Architectures.OnionArchitecture onion = Architectures.onionArchitecture().domainModels("..model..");
}
