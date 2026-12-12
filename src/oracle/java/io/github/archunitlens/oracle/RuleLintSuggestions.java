package io.github.archunitlens.oracle;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchCondition;

import java.util.List;

import static com.tngtech.archunit.core.domain.JavaAccess.Predicates.target;
import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.name;
import static com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner;
import static com.tngtech.archunit.core.domain.properties.HasParameterTypes.Predicates.rawParameterTypes;
import static com.tngtech.archunit.lang.conditions.ArchConditions.accessFieldWhere;
import static com.tngtech.archunit.lang.conditions.ArchConditions.callMethodWhere;

/**
 * The replacements that the rule lint suggests for an exact owner with subtypes, as the inspection test pins them. The
 * compilation of the oracle source set proves that they are valid ArchUnit; ArchUnit Lens does not evaluate
 * {@code ...Where} rules, so the differential corpus cannot carry them. A call form needs
 * {@code JavaCall.Predicates.target}, which the message names; a field form needs {@code JavaAccess.Predicates.target}.
 * Both are imported here, as in a rule file that holds both forms; the oracle compilation fails on {@code -Xlint:static}
 * if a call form chains its {@code .and(...)} into the static {@code DescribedPredicate.and}, which drops the predicates
 * before it.
 */
final class RuleLintSuggestions {
    static final List<ArchCondition<JavaClass>> SUGGESTIONS = List.of(
            callMethodWhere(target(rawParameterTypes(new String[0])).and(target(owner(assignableTo(Base.class)))).and(target(name("work")))),
            callMethodWhere(target(rawParameterTypes(String.class)).and(target(owner(assignableTo(Base.class)))).and(target(name("work")))),
            callMethodWhere(target(rawParameterTypes("java.lang.String")).and(target(owner(assignableTo("com.example.lint.Base")))).and(target(name("work")))),
            callMethodWhere(target(rawParameterTypes(new String[0])).and(target(owner(assignableTo(Throwable.class)))).and(target(name("printStackTrace")))),
            accessFieldWhere(target(owner(assignableTo(Base.class))).and(target(name("counter")))));

    private RuleLintSuggestions() {
    }

    /** Stands in for {@code com.example.lint.Base} of the inspection test fixture. */
    private static final class Base {
    }
}
