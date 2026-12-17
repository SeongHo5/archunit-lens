package com.example.app;

// Both calls run in ArgumentsAndEnclosing, value() in the arguments of the anonymous class creation.
public class ArgumentsAndEnclosing {
    Base make() {
        Util.other();
        return new Base(Util.value()) {
        };
    }
}
