package com.example.selector.type;

// javac adds the outer instance to the constructor of Inner: its raw parameter types are (Holder, int).
public class Holder {
    private Holder() {
    }

    public class Inner {
        public Inner(int size) {
        }
    }

    public static class Nested {
        public Nested(int size) {
        }
    }
}
