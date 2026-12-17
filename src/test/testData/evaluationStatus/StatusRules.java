package com.rules;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.helper.Base;
import com.helper.Helper;
import com.withheld.annotations.Marker;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.compliant")
class CompliantRules {
    @ArchTest
    static final ArchRule compliant_classes_end_with_Service = classes().that().resideInAPackage("..compliant..")
            .should().haveSimpleNameEndingWith("Service");
}

@AnalyzeClasses(packages = "com.meta")
class MetaRules {
    @ArchTest
    static void meta_method_rule(Object classes) {
    }
}

@AnalyzeClasses(packages = "com.mixed")
class MixedRules {
    @ArchTest
    static final ArchRule mixed_classes_end_with_Service = classes().that().resideInAPackage("..mixed..")
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static void mixed_method_rule(Object classes) {
    }
}

@AnalyzeClasses(packages = "com.withheld")
class WithheldRules {
    @ArchTest
    static final ArchRule marked_classes_end_with_Service = classes().that().areAnnotatedWith(Marker.class)
            .should().haveSimpleNameEndingWith("Service");
}

@AnalyzeClasses(packages = "com.partial")
class PartialRules {
    @ArchTest
    static final ArchRule partial_marked_classes_end_with_Service = classes().that().areAnnotatedWith(Marker.class)
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule marked_methods_are_static = methods().that().areAnnotatedWith(Marker.class)
            .should().beStatic();
}

@AnalyzeClasses(packages = "com.access")
class AccessRules {
    @ArchTest
    static final ArchRule marked_classes_do_not_touch = noClasses().that().areAnnotatedWith(Marker.class)
            .should().callMethod(Helper.class, "touch");
}

@AnalyzeClasses(packages = "com.entity")
class EntityRules {
    @ArchTest
    static final ArchRule entities_extend_Base = classes().that().haveSimpleNameEndingWith("Entity")
            .should().beAssignableTo(Base.class);
}
