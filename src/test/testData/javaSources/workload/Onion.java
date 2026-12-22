package com.example.rules;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.example") class Onion {
    @ArchTest static final ArchRule onion = onionArchitecture().domainModels("..infra..").adapter("app", "..app..");
}
