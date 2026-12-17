package com.example.sel.ctor;

public class Widget {
    public Widget() {
    }

    Widget(int size) {
    }

    private Widget(String name) {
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
