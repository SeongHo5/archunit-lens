package com.example;

class LambdaAccess {
    Runnable printer(java.lang.Throwable failure) {
        return () -> failure.printStackTrace();
    }
}
