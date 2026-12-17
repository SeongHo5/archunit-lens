package io.github.archunitlens.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Temporary for #277: the name sets of the class positions as `main` declares them before the specification table.
 * The derived sets must equal them. Removed again once the table is in place.
 */
class ClassLeafNameSnapshotTest {
    @Test
    fun classPredicateLeafNames() {
        assertEquals(
            setOf(
                "areAnnotatedWith", "areAnnotations", "areAnonymousClasses", "areAssignableFrom", "areAssignableTo", "areEnums",
                "areInnerClasses", "areInterfaces", "areLocalClasses", "areMemberClasses", "areMetaAnnotatedWith",
                "areNestedClasses", "areNotAnnotatedWith", "areNotAnnotations", "areNotAnonymousClasses", "areNotAssignableFrom",
                "areNotAssignableTo", "areNotEnums", "areNotInnerClasses", "areNotInterfaces", "areNotLocalClasses",
                "areNotMemberClasses", "areNotMetaAnnotatedWith", "areNotNestedClasses", "areNotPackagePrivate", "areNotPrivate",
                "areNotProtected", "areNotPublic", "areNotRecords", "areNotTopLevelClasses", "arePackagePrivate", "arePrivate",
                "areProtected", "arePublic", "areRecords", "areTopLevelClasses", "doNotHaveFullyQualifiedName", "doNotHaveModifier",
                "doNotHaveSimpleName", "doNotImplement", "haveFullyQualifiedName", "haveModifier", "haveNameMatching",
                "haveNameNotMatching", "haveSimpleName", "haveSimpleNameContaining", "haveSimpleNameEndingWith",
                "haveSimpleNameNotContaining", "haveSimpleNameNotEndingWith", "haveSimpleNameNotStartingWith",
                "haveSimpleNameStartingWith", "implement", "resideInAPackage", "resideInAnyPackage", "resideOutsideOfPackage",
                "resideOutsideOfPackages",
            ),
            ArchRuleParser.CLASS_PREDICATE_LEAF_NAMES,
        )
    }

    @Test
    fun classConditionLeafNames() {
        assertEquals(
            setOf(
                "beAnnotatedWith", "beAnonymousClasses", "beAssignableFrom", "beAssignableTo", "beEnums", "beInnerClasses",
                "beInterfaces", "beLocalClasses", "beMemberClasses", "beMetaAnnotatedWith", "beNestedClasses", "bePackagePrivate",
                "bePrivate", "beProtected", "bePublic", "beRecords", "beTopLevelClasses", "haveFullyQualifiedName", "haveModifier",
                "haveNameMatching", "haveNameNotMatching", "haveSimpleName", "haveSimpleNameContaining", "haveSimpleNameEndingWith",
                "haveSimpleNameNotContaining", "haveSimpleNameNotEndingWith", "haveSimpleNameNotStartingWith",
                "haveSimpleNameStartingWith", "implement", "notBeAnnotatedWith", "notBeAnonymousClasses", "notBeAssignableFrom",
                "notBeAssignableTo", "notBeEnums", "notBeInnerClasses", "notBeInterfaces", "notBeLocalClasses", "notBeMemberClasses",
                "notBeMetaAnnotatedWith", "notBeNestedClasses", "notBePackagePrivate", "notBePrivate", "notBeProtected",
                "notBePublic", "notBeRecords", "notBeTopLevelClasses", "notHaveFullyQualifiedName", "notHaveModifier",
                "notHaveSimpleName", "notImplement", "resideInAPackage", "resideInAnyPackage", "resideOutsideOfPackage",
                "resideOutsideOfPackages",
            ),
            ArchRuleParser.CLASS_CONDITION_LEAF_NAMES,
        )
    }

    @Test
    fun memberDeclaringClassPredicateLeafNames() {
        assertEquals(
            setOf(
                "areAnnotatedWith", "areAssignableTo", "areEnums", "areInterfaces", "areMetaAnnotatedWith", "areNotAnnotatedWith",
                "areNotEnums", "areNotInterfaces", "haveSimpleNameEndingWith", "haveSimpleNameNotEndingWith", "implement",
                "resideInAPackage", "resideInAnyPackage",
            ),
            ArchRuleParser.MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES,
        )
    }

    @Test
    fun codeAccessConditionLeafNames() {
        assertEquals(
            setOf(
                "accessField", "callConstructor", "callMethod",
            ),
            ArchRuleParser.CODE_ACCESS_CONDITION_LEAF_NAMES,
        )
    }

    @Test
    fun typeNameArgumentNames() {
        assertEquals(
            setOf(
                "areAnnotatedWith", "areAssignableFrom", "areAssignableTo", "areMetaAnnotatedWith", "areNotAnnotatedWith",
                "areNotAssignableFrom", "areNotAssignableTo", "areNotMetaAnnotatedWith", "beAnnotatedWith", "beAssignableFrom",
                "beAssignableTo", "beMetaAnnotatedWith", "doNotImplement", "haveRawReturnType", "implement", "notBeAnnotatedWith",
                "notBeAssignableFrom", "notBeAssignableTo", "notBeMetaAnnotatedWith", "notImplement",
            ),
            ArchRuleParser.TYPE_NAME_ARGUMENT_NAMES,
        )
    }
}
