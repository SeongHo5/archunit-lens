package io.github.archunitlens.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Temporary snapshot for #166: the member leaf name sets and argument expectations as `main` computes them before the
 * member positions become rows of `DslSpec.kt`. The refactor must derive the same values; the snapshot is removed once
 * it has.
 */
class MemberLeafNameSnapshotTest {
    @Test
    fun memberPredicateLeafNames() {
        assertEquals(setOf("areAnnotatedWith", "areMetaAnnotatedWith"), ArchRuleParser.MEMBER_PREDICATE_LEAF_NAMES)
    }

    @Test
    fun memberConditionLeafNames() {
        assertEquals(
            listOf(
                "bePrivate", "notBePrivate", "bePublic", "notBePublic", "beProtected", "notBeProtected",
                "bePackagePrivate", "notBePackagePrivate", "beStatic", "notBeStatic", "beFinal", "notBeFinal",
                "beAnnotatedWith", "notBeAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
                "haveName", "notHaveName", "haveNameMatching", "haveRawReturnType",
            ),
            ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES.toList(),
        )
    }

    @Test
    fun argumentExpectationNames() {
        assertEquals(ARGUMENT_EXPECTATION_NAMES, ArchRuleParser.ARGUMENT_EXPECTATION_NAMES.toSortedSet())
    }

    @Test
    fun typeNameArgumentNames() {
        assertEquals(TYPE_NAME_ARGUMENT_NAMES, ArchRuleParser.TYPE_NAME_ARGUMENT_NAMES.toSortedSet())
    }

    @Test
    fun memberFallbackTypeNames() {
        assertEquals(
            sortedSetOf(
                "areAnnotatedWith", "areMetaAnnotatedWith", "areNotAnnotatedWith", "areNotMetaAnnotatedWith",
                "beAnnotatedWith", "notBeAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
                "areAssignableTo", "areNotAssignableTo", "implement", "doNotImplement", "haveRawReturnType",
            ),
            ArchRuleParser.MEMBER_FALLBACK_TYPE_NAMES.toSortedSet(),
        )
    }

    /** The seven member-only names that the hand list of `ARGUMENT_EXPECTATIONS` held, checked through their reasons. */
    @Test
    fun memberOnlyArgumentExpectations() {
        listOf("beStatic", "notBeStatic", "beFinal", "notBeFinal").forEach { name ->
            assertEquals(setOf(UnsupportedReason.InvalidArity(name, "0", 1)), ArchRuleParser.callOwnReasons(RawCall(name, listOf(RawArgument.StringLiteral(0, "x")))))
            assertEquals(emptySet<UnsupportedReason>(), ArchRuleParser.callOwnReasons(RawCall(name, emptyList())))
        }
        listOf("haveName", "notHaveName").forEach { name ->
            assertEquals(setOf(UnsupportedReason.InvalidArity(name, "1", 0)), ArchRuleParser.callOwnReasons(RawCall(name, emptyList())))
            assertEquals(
                setOf(UnsupportedReason.UnsupportedArgument(name, 0, "class literal")),
                ArchRuleParser.callOwnReasons(RawCall(name, listOf(RawArgument.ClassLiteral(0, "Foo", "com.example.Foo")))),
            )
            assertEquals(emptySet<UnsupportedReason>(), ArchRuleParser.callOwnReasons(RawCall(name, listOf(RawArgument.StringLiteral(0, "x")))))
        }
        assertEquals(
            setOf(UnsupportedReason.UnsupportedArgument("haveRawReturnType", 0, "lambda")),
            ArchRuleParser.callOwnReasons(RawCall("haveRawReturnType", listOf(RawArgument.Lambda(0)))),
        )
        assertEquals(
            setOf(UnsupportedReason.UnresolvedSymbol("haveRawReturnType", "Missing")),
            ArchRuleParser.callOwnReasons(RawCall("haveRawReturnType", listOf(RawArgument.ClassLiteral(0, "Missing", null)))),
        )
    }

    private companion object {
        val ARGUMENT_EXPECTATION_NAMES = sortedSetOf(
            "accessField", "and", "andShould", "areAnnotatedWith", "areAnnotations", "areAnonymousClasses", "areAssignableFrom",
            "areAssignableTo", "areDeclaredInClassesThat", "areEnums", "areInnerClasses", "areInterfaces", "areLocalClasses",
            "areMemberClasses", "areMetaAnnotatedWith", "areNestedClasses", "areNotAnnotatedWith", "areNotAnnotations",
            "areNotAnonymousClasses", "areNotAssignableFrom", "areNotAssignableTo", "areNotEnums", "areNotInnerClasses",
            "areNotInterfaces", "areNotLocalClasses", "areNotMemberClasses", "areNotMetaAnnotatedWith", "areNotNestedClasses",
            "areNotPackagePrivate", "areNotPrivate", "areNotProtected", "areNotPublic", "areNotRecords", "areNotTopLevelClasses",
            "arePackagePrivate", "arePrivate", "areProtected", "arePublic", "areRecords", "areTopLevelClasses", "beAnnotatedWith",
            "beAnonymousClasses", "beAssignableFrom", "beAssignableTo", "beEnums", "beFinal", "beInnerClasses", "beInterfaces",
            "beLocalClasses", "beMemberClasses", "beMetaAnnotatedWith", "beNestedClasses", "bePackagePrivate", "bePrivate",
            "beProtected", "bePublic", "beRecords", "beStatic", "beTopLevelClasses", "callConstructor", "callMethod", "classes",
            "constructors", "dependOnClassesThat", "doNotHaveFullyQualifiedName", "doNotHaveSimpleName", "doNotImplement", "fields",
            "haveFullyQualifiedName", "haveName", "haveNameMatching", "haveNameNotMatching", "haveRawReturnType", "haveSimpleName",
            "haveSimpleNameContaining", "haveSimpleNameEndingWith", "haveSimpleNameNotContaining", "haveSimpleNameNotEndingWith",
            "haveSimpleNameNotStartingWith", "haveSimpleNameStartingWith", "implement", "methods", "noClasses", "noFields",
            "noMethods", "notBeAnnotatedWith", "notBeAnonymousClasses", "notBeAssignableFrom", "notBeAssignableTo", "notBeEnums",
            "notBeFinal", "notBeInnerClasses", "notBeInterfaces", "notBeLocalClasses", "notBeMemberClasses",
            "notBeMetaAnnotatedWith", "notBeNestedClasses", "notBePackagePrivate", "notBePrivate", "notBeProtected",
            "notBePublic", "notBeRecords", "notBeStatic", "notBeTopLevelClasses", "notHaveFullyQualifiedName", "notHaveName",
            "notHaveSimpleName", "notImplement", "or", "orShould", "resideInAPackage", "resideInAnyPackage",
            "resideOutsideOfPackage", "resideOutsideOfPackages", "should", "that",
        )

        val TYPE_NAME_ARGUMENT_NAMES = sortedSetOf(
            "areAnnotatedWith", "areAssignableFrom", "areAssignableTo", "areMetaAnnotatedWith", "areNotAnnotatedWith",
            "areNotAssignableFrom", "areNotAssignableTo", "areNotMetaAnnotatedWith", "beAnnotatedWith", "beAssignableFrom",
            "beAssignableTo", "beMetaAnnotatedWith", "doNotImplement", "haveRawReturnType", "implement", "notBeAnnotatedWith",
            "notBeAssignableFrom", "notBeAssignableTo", "notBeMetaAnnotatedWith", "notImplement",
        )
    }
}
