package com.example.app;

// value() runs in ArgumentsAndBody and other() in ArgumentsAndBody$1, so neither class makes both calls.
public class ArgumentsAndBody {
    Base make() {
        return new Base(Util.value()) {
            @Override
            public void run() {
                Util.other();
            }
        };
    }
}
