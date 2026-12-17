package com.example.app;

// value() runs in NestedArguments: it is an argument of an anonymous class creation that is itself an argument of
// another anonymous class creation.
public class NestedArguments {
    Base nested() {
        Util.other();
        return new Base(new Base(Util.value()) {
        }.hashCode()) {
        };
    }
}
