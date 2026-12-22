package com.example.removedclass;

public class AssertMessage {
    public AssertMessage() {
    }

    public static void constant() {
        assert true : new Object() {
        };
    }

    public static void computed(boolean open) {
        assert open : new Object() {
        };
    }

    public static void constantFalse() {
        assert false : new Object() {
        };
    }
}
