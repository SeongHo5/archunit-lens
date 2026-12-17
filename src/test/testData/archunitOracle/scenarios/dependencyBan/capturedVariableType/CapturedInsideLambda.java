package com.example.domain;

import com.example.shared.Holder;

import java.util.function.Supplier;

// The anonymous class is declared in a lambda body and captures a variable of the method around the lambda.
public class CapturedInsideLambda {
    Supplier<Runnable> task() {
        var infra = Holder.get();
        return () -> new Runnable() {
            @Override
            public void run() {
                Holder.consume(infra);
            }
        };
    }
}
