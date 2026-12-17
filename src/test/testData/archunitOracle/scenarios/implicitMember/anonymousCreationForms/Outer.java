package com.example.forms;

public class Outer {
    private Outer() {
    }

    public class Inner {
        private Inner(int size) {
        }

        public Inner() {
        }
    }

    static Object make(Outer outer) {
        return outer.new Inner() {
        };
    }
}
