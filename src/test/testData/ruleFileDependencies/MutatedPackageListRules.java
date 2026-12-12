package com.example.rules;

import com.example.lib.ListBase;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MutatedPackageListRules {
    private static final String[] PACKAGES = {"..util.."};

    @ArchTest
    static final ArchRule util_records = classes().that().resideInAnyPackage(PACKAGES)
            .should().beRecords();

    static class Mutator extends ListBase {
        static void mutate() {
            PACKAGES[0] = "..changed..";
        }
    }
}
