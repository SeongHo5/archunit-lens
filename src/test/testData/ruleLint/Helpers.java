package com.example.lint;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;

// Project helpers with the names of ArchUnit leaves; the rule lint checks only calls that resolve to ArchUnit.
final class Helpers {
    private Helpers() {
    }

    static DescribedPredicate<JavaClass> resideInAPackage(String packageIdentifier) {
        return null;
    }

    static String packageOf(String packageIdentifier) {
        return packageIdentifier;
    }
}
