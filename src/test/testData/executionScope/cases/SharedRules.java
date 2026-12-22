package com.example.arch;

import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

public abstract class SharedRules {
    @ArchTest
    static final ArchRule shared_rule = classes().should().beInterfaces();
}
