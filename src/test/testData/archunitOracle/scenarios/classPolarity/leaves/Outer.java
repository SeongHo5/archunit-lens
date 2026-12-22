package com.example.polarity;

public class Outer {
    Port anonymous = new Port() {
    };

    void run() {
        class Local extends Base {
        }
    }

    protected static class Member {
    }

    private class Inner {
    }
}
