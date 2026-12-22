import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noConstructors;

// A private constructor of a local class or of a class nested in one (#159, #325). javac below bytecode target 11 drops
// its private when a nest mate calls it. The target is not known, so ArchUnit Lens leaves private and package-private of
// it undecided, explicit or default, and decides every other access. The controls are the same constructors of a class
// that is not local, which keep private for every target, and of a local enum, which needs target 16.
@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest static final ArchRule constructors_are_private = constructors().should().bePrivate();
    @ArchTest static final ArchRule constructors_are_public = constructors().should().bePublic();
    @ArchTest static final ArchRule constructors_are_not_public = constructors().should().notBePublic();
    @ArchTest static final ArchRule no_private_constructor = noConstructors().should().bePrivate();
    @ArchTest static final ArchRule no_package_private_constructor = noConstructors().should().bePackagePrivate();
}
