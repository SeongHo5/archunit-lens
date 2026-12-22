package com.example.api;

class Locals {
    private Locals() {}
    private static class Member {}
    void run() {
        class Local {
            private Local() {}
            private class DefaultStep {}
            class ExplicitStep { private ExplicitStep() {} }
            class OpenStep {}
        }
        Object anonymous = new Object() { class AnonymousStep { private AnonymousStep() {} } };
        enum Level { LOW; private Level() {} }
    }
}
