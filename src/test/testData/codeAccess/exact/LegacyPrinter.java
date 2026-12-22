package com.example;

class LegacyPrinter {
    void print(java.lang.Throwable failure) {
        java.lang.System.out.println("failed");
        java.lang.System.err.println("failed");
        failure.printStackTrace();
    }
}
