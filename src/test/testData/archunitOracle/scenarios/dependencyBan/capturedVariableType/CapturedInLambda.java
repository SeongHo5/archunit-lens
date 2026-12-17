package com.example.domain;

import com.example.shared.Holder;

// A lambda inside the anonymous class reads the variable, so the anonymous class captures it.
public class CapturedInLambda {
    Runnable task() {
        var infra = Holder.get();
        return new Runnable() {
            @Override
            public void run() {
                Runnable inner = () -> Holder.consume(infra);
                inner.run();
            }
        };
    }
}
