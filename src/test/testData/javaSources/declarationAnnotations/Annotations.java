package com.example.decl;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.SOURCE) @interface SourceOnly {}
@Retention(RetentionPolicy.CLASS) @interface ClassKept {}
@Retention(RetentionPolicy.RUNTIME) @interface RuntimeKept {}
@interface DefaultKept {}
@Retention(RetentionPolicy.UNKNOWN) @interface UnknownRetention {}
@Retention(RetentionPolicy.RUNTIME) @interface Foos { Foo[] value(); }
@Repeatable(Foos.class) @Retention(RetentionPolicy.RUNTIME) @interface Foo {}
@Repeatable(MissingContainer.class) @interface UnknownContainer {}
@interface NotRepeatable {}
@Target(ElementType.TYPE_USE) @interface TypeUseOnly {}
@Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD, ElementType.CONSTRUCTOR, ElementType.TYPE_USE}) @interface DeclarationAndTypeUse {}
@Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD, ElementType.CONSTRUCTOR}) @interface DeclarationOnly {}
@Target({ElementType.FIELD, ElementType.TYPE_USE}) @interface FieldAndTypeUse {}
@Target(ElementType.UNKNOWN) @interface UnknownTarget {}
@interface Marker {}
@Repeatable(MetaFoos.class) @Marker @interface MetaFoo {}
@interface MetaFoos { MetaFoo[] value(); }
@Target(ElementType.TYPE_USE) @Marker @interface TypeUseMeta {}
