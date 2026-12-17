package com.example.app;

import com.example.lib.Base;
import com.example.lib.Task;
import com.example.lib.Util;

public class AnonymousArguments {
    // value() runs in AnonymousArguments and other() in the anonymous class, so neither class makes both calls.
    Task argumentsAndBody() {
        return new Task(Util.value()) {
            @Override
            public void run() {
                Util.other();
            }
        };
    }

    static class ArgumentsAndEnclosing {
        Task make() {
            Util.other(); // enclosing-other
            return new Task(Util.value()) { // enclosing-value
            };
        }
    }

    static class NestedArguments {
        Task make() {
            Util.other(); // nested-other
            return new Task(new Task(Util.value()) { // nested-value
            }.hashCode()) {
            };
        }
    }

    // The anonymous class calls Base() from its constructor and value() from its field initializer.
    Object anonymousBoth() {
        return new Base() { // anonymous-base
            int value = Util.value(); // anonymous-value
        };
    }

    // The implicit super() of the constructor and value() in a method.
    static class GeneratedBoth extends Base { // generated-base
        int read() {
            return Util.value(); // generated-value
        }
    }

    // The implicit super() of the constructor and value() in the arguments of an anonymous class creation.
    static class GeneratedAndArgument extends Base { // argument-base
        Task make() {
            return new Task(Util.value()) { // argument-value
            };
        }
    }
}
