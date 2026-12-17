package com.example.shared;

import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

// Same simple name and constant name as ArchUnit's predefined rule, with a rule that would warn on every annotated
// field if ArchUnit Lens took it for ArchUnit's.
public final class GeneralCodingRules {
    public static final ArchRule NO_CLASSES_SHOULD_USE_FIELD_INJECTION = noFields().should().beAnnotatedWith(Deprecated.class);
}
