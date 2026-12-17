package com.example.domain;

import com.example.shared.Holder;

// The variable is declared in a method of the anonymous class, so only the local class inside it captures it.
public class CapturedInsideAnonymousClass {
    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
                var infra = Holder.get();
                class Local {
                    void use() {
                        Holder.consume(infra);
                    }
                }
                new Local().use();
            }
        };
    }
}
