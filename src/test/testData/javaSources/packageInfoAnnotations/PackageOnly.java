package com.example.decl;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target(ElementType.PACKAGE) @interface PackageOnly {}
@Target(ElementType.PACKAGE) @com.example.decl.Marker @interface MetaPackageOnly {}
