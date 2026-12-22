package com.example;
import static java.lang.System.lineSeparator;
class OwnerCalls extends java.lang.Throwable {
    void run(java.lang.Throwable parent, java.lang.Exception other) {
        printStackTrace();
        this.printStackTrace();
        super.printStackTrace();
        parent.printStackTrace();
        other.printStackTrace();
        lineSeparator();
        java.lang.System.lineSeparator();
    }
    class Inner {
        void run() { printStackTrace(); }
    }
}
class StaticOwnerCalls extends TraceSupport {
    void run() {
        staticTrace();
        StaticOwnerCalls.staticTrace();
        TraceSupport.staticTrace();
    }
    class Inner {
        void run() { staticTrace(); }
    }
}
