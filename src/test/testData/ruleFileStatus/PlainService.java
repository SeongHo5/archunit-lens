package com.example.service;

class PlainService {
    static final String NAME = "service";

    static final Object RULE = resideInAPackage("shop...service");

    static Object resideInAPackage(String name) {
        return name;
    }
}
