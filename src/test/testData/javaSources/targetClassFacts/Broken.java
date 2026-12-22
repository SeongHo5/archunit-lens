package com.example;
class NoSuperclass extends Generated {}
class Subclass extends NoSuperclass {}
class NoInterface implements GeneratedPort {}
interface NoParent extends GeneratedPort {}
@GeneratedMark class NoAnnotation {}
class Complete implements Runnable { public void run() {} }
