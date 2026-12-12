package com.example.suppression;

// Every top-level class is one form of suppression; each one depends on com.example.forbidden.Api.
class Unsuppressed {
    com.example.forbidden.Api field;
}

@SuppressWarnings("ArchUnitLens")
class ClassAnnotation {
    com.example.forbidden.Api field;
}

@SuppressWarnings({"unchecked", "ArchUnitLens"})
class ClassAnnotationArray {
    com.example.forbidden.Api field;
}

@SuppressWarnings(value = "ArchUnitLens")
class ClassAnnotationNamedValue {
    com.example.forbidden.Api field;
}

@SuppressWarnings("unchecked, ArchUnitLens")
class ClassAnnotationCommaList {
    com.example.forbidden.Api field;
}

@SuppressWarnings(Ids.LENS)
class ClassAnnotationConstant {
    com.example.forbidden.Api field;
}

@SuppressWarnings({"ArchUnitLens", "ArchUnitLensSuppression"})
class ClassAnnotationWithNoticeId {
    com.example.forbidden.Api field;
}

@SuppressWarnings("ALL")
class ClassAnnotationAll {
    com.example.forbidden.Api field;
}

@SuppressWarnings("all")
class ClassAnnotationLowerCaseAll {
    com.example.forbidden.Api field;
}

@SuppressWarnings("unrelated")
class ClassAnnotationOtherId {
    com.example.forbidden.Api field;
}

@SuppressWarnings("ArchUnitLensRuleLint")
class ClassAnnotationRuleLintId {
    com.example.forbidden.Api field;
}

class MethodAnnotation {
    @SuppressWarnings("ArchUnitLens")
    void method() {
        System.out.println(com.example.forbidden.Api.class);
    }
}

class FieldAnnotation {
    @SuppressWarnings("ArchUnitLens")
    com.example.forbidden.Api field;
}

class LocalVariableAnnotation {
    void method() {
        @SuppressWarnings("ArchUnitLens")
        com.example.forbidden.Api local = null;
    }
}

class ParameterAnnotation {
    void method(@SuppressWarnings("ArchUnitLens") com.example.forbidden.Api parameter) {
    }
}

class StatementComment {
    void method() {
        //noinspection ArchUnitLens
        System.out.println(com.example.forbidden.Api.class);
    }
}

class StatementCommentList {
    void method() {
        //noinspection unchecked,ArchUnitLens
        System.out.println(com.example.forbidden.Api.class);
    }
}

class StatementCommentAll {
    void method() {
        //noinspection ALL
        System.out.println(com.example.forbidden.Api.class);
    }
}

class StatementCommentOtherId {
    void method() {
        //noinspection unrelated
        System.out.println(com.example.forbidden.Api.class);
    }
}

class StatementBlockComment {
    void method() {
        /* noinspection ArchUnitLens */
        System.out.println(com.example.forbidden.Api.class);
    }
}

class OuterStatementComment {
    void method(boolean condition) {
        //noinspection ArchUnitLens
        if (condition) {
            System.out.println(com.example.forbidden.Api.class);
        }
    }
}

class DeclarationStatementComment {
    void method() {
        //noinspection ArchUnitLens
        com.example.forbidden.Api local = null;
    }
}

class FieldComment {
    //noinspection ArchUnitLens
    com.example.forbidden.Api field;
}

class MethodComment {
    //noinspection ArchUnitLens
    void method() {
        System.out.println(com.example.forbidden.Api.class);
    }
}

//noinspection ArchUnitLens
class ClassComment {
    com.example.forbidden.Api field;
}

/** @noinspection ArchUnitLens */
class ClassDocTag {
    com.example.forbidden.Api field;
}

class MethodDocTag {
    /** @noinspection ArchUnitLens */
    void method() {
        System.out.println(com.example.forbidden.Api.class);
    }
}

class FieldDocTag {
    /** @noinspection ArchUnitLens */
    com.example.forbidden.Api field;
}

class FieldDocTagAll {
    /** @noinspection ALL */
    com.example.forbidden.Api field;
}

@SuppressWarnings({"ALL", "ArchUnitLens"})
class ClassAnnotationAllWithId {
    com.example.forbidden.Api field;
}

@SuppressWarnings(Ids.OTHER)
class ClassAnnotationOtherConstant {
    com.example.forbidden.Api field;
}

@SuppressWarnings("ArchUnitLensX")
class ClassAnnotationLongerId {
    com.example.forbidden.Api field;
}

@com.example.suppression.fake.SuppressWarnings("ArchUnitLens")
class ClassAnnotationNotJavaLang {
    com.example.forbidden.Api field;
}

// Does not compile: the platform reads the first attribute only.
@SuppressWarnings(value = "unrelated", other = "ArchUnitLens")
class ClassAnnotationSecondAttribute {
    com.example.forbidden.Api field;
}

// Does not compile: SuppressWarnings has no TYPE_PARAMETER target.
class TypeParameterAnnotation<@SuppressWarnings("ArchUnitLens") T extends com.example.forbidden.Api> {
}

class ParameterAnnotationBody {
    void method(@SuppressWarnings("ArchUnitLens") String parameter) {
        System.out.println(com.example.forbidden.Api.class);
    }
}

record RecordComponentUnsuppressed(com.example.forbidden.Api component) {
}

record RecordComponentAnnotation(@SuppressWarnings("ArchUnitLens") com.example.forbidden.Api component) {
}

class StatementCommentBlankSeparated {
    void method() {
        //noinspection unrelated ArchUnitLens
        System.out.println(com.example.forbidden.Api.class);
    }
}

class FieldSecondDocTag {
    /**
     * @noinspection unrelated
     * @noinspection ArchUnitLens
     */
    com.example.forbidden.Api field;
}

class LocalClassDocTag {
    void method() {
        /** @noinspection ArchUnitLens */
        class Local {
            com.example.forbidden.Api field;
        }
    }
}

@javax.annotation.processing.Generated("tool")
class GeneratedClass {
    com.example.forbidden.Api field;
}
