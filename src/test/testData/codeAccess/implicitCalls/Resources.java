package com.example.app;

import com.example.lib.Res;
import com.example.lib.SubRes;

public class Resources {
    static final boolean DEBUG = false;

    private final SubRes field = new SubRes();

    void single() {
        try (Res resource = new Res()) { // single
            resource.hashCode();
        }
    }

    void multiple() {
        try (Res first = new Res(); // multiple-first
             SubRes second = new SubRes()) { // multiple-second
            first.hashCode();
        }
    }

    void localReference() {
        Res resource = new Res();
        try (resource) { // local-reference
            resource.hashCode();
        }
    }

    void fieldReference() {
        try (field) { // field-reference
            field.hashCode();
        }
    }

    void autoCloseable() throws Exception {
        try (AutoCloseable resource = new Res()) { // auto-closeable
            resource.hashCode();
        }
    }

    void inferred() {
        try (var resource = new SubRes()) { // inferred
            resource.hashCode();
        }
    }

    <T extends SubRes> void typeVariable(T resource) {
        try (resource) { // type-variable
            resource.hashCode();
        }
    }

    <T extends Object & AutoCloseable> void intersectionBound(T resource) throws Exception {
        try (resource) { // intersection-bound
            resource.hashCode();
        }
    }

    void explicit() {
        new Res().close(); // explicit
    }

    // javac removes the branch of a constant false condition with the statement.
    void removed() {
        if (DEBUG) {
            try (Res resource = new Res()) {
                resource.hashCode();
            }
        }
    }
}
