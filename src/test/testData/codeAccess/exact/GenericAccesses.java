package com.example;

class GenericAccesses<
        T extends java.lang.Throwable,
        E extends java.lang.Exception,
        C extends CustomFailure,
        U> {
    void inspect(T exactBound, E differentBound, C overriddenBound, U unbounded) {
        exactBound.printStackTrace();
        differentBound.printStackTrace();
        overriddenBound.printStackTrace();
        overriddenBound.printStackTrace("overload");
        unbounded.toString();
    }
}

class CustomFailure extends java.lang.Exception {
    @Override public void printStackTrace() {}
    void printStackTrace(java.lang.String message) {}
}
