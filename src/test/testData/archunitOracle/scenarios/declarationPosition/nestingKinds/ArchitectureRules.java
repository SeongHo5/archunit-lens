import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

@com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
    @ArchTest
    static final ArchRule classes_are_top_level = classes()
            .that().resideInAPackage("..position..")
            .should().beTopLevelClasses();

    @ArchTest
    static final ArchRule nested_classes_are_not_top_level = classes()
            .that().areNestedClasses()
            .should().notBeTopLevelClasses();

    @ArchTest
    static final ArchRule inner_classes_are_member_classes = classes()
            .that().areInnerClasses()
            .should().beMemberClasses();

    @ArchTest
    static final ArchRule static_nested_classes_are_member_classes = classes()
            .that().areNotInnerClasses().and().areNestedClasses()
            .should().beMemberClasses();

    @ArchTest
    static final ArchRule member_classes_are_not_inner = classes()
            .that().areMemberClasses()
            .should().notBeInnerClasses();

    @ArchTest
    static final ArchRule local_classes_are_inner = classes()
            .that().areLocalClasses()
            .should().beInnerClasses();

    @ArchTest
    static final ArchRule anonymous_classes_are_not_local = classes()
            .that().areAnonymousClasses()
            .should().notBeLocalClasses();

    @ArchTest
    static final ArchRule unnamed_or_local_classes_are_local = classes()
            .that().areLocalClasses().or().areAnonymousClasses()
            .should().beLocalClasses();

    @ArchTest
    static final ArchRule non_member_nested_classes_are_anonymous = classes()
            .that().areNotTopLevelClasses().and().areNotMemberClasses()
            .should().beAnonymousClasses();

    @ArchTest
    static final ArchRule member_classes_are_not_anonymous = classes()
            .that().areMemberClasses()
            .should().notBeAnonymousClasses();

    @ArchTest
    static final ArchRule named_classes_are_not_nested = classes()
            .that().areNotAnonymousClasses().and().areNotLocalClasses()
            .should().notBeNestedClasses();

    @ArchTest
    static final ArchRule top_level_classes_are_not_inner_or_member = classes()
            .that().areTopLevelClasses().and().areNotNestedClasses()
            .should().notBeInnerClasses().andShould().notBeMemberClasses();

    @ArchTest
    static final ArchRule non_top_level_classes_are_nested = classes()
            .that().areNotTopLevelClasses()
            .should().beNestedClasses();
}
