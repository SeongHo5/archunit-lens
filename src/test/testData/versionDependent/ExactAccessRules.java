package com.example.rules;

import com.example.clients.Vault;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Each exact access condition alone and two of them joined, then a class rule, which reads no access. */
@AnalyzeClasses(packages = "com.example")
class ExactAccessRules {
    @ArchTest
    static final ArchRule no_field = noClasses().that().haveSimpleName("Inner")
            .should().accessField(Vault.class, "secret");

    @ArchTest
    static final ArchRule no_method = noClasses().that().haveSimpleName("Inner")
            .should().callMethod(Vault.class, "open");

    @ArchTest
    static final ArchRule no_constructor = noClasses().that().haveSimpleName("Inner")
            .should().callConstructor(Vault.class);

    @ArchTest
    static final ArchRule no_field_or_method = noClasses().that().haveSimpleName("Inner")
            .should().accessField(Vault.class, "secret").orShould().callMethod(Vault.class, "open");

    @ArchTest
    static final ArchRule top_level = classes().that().haveSimpleName("Inner").should().beTopLevelClasses();
}
