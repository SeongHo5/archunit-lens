package com.example;
class Nest {
    private Nest(java.lang.String value) {}
    static class Mate {
        Object make() { return new Nest("x"); }
    }
}
