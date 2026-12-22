package com.example;

import static java.lang.System.out;

class ResolvedAccesses {
    void inspect(java.lang.Throwable exact, java.lang.Exception inherited, CustomFailure overridden) {
        out.println("exact static import use");
        Other.out.println("different owner");
        exact.printStackTrace();
        inherited.printStackTrace();
        overridden.printStackTrace();
        overridden.printStackTrace("overload");
    }
}

class CustomFailure extends java.lang.Exception {
    @Override public void printStackTrace() {}
    void printStackTrace(java.lang.String message) {}
}
