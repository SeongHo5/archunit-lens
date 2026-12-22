package com.example.local;

public class MemberConstructors {
    public MemberConstructors() {
    }

    public static Object explicit() {
        return new Explicit();
    }

    public static Object implicit() {
        return new Default();
    }

    static class Explicit {
        private Explicit() {
        }
    }

    private static class Default {
    }
}
