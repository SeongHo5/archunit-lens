package com.example.domain;

import com.example.shared.Holder;

// Only the anonymous class nested in the outer anonymous class reads the variable. The outer anonymous class
// captures it, and the nested one reads it through the outer instance.
public class CapturedForNestedClass {
    Runnable task() {
        var infra = Holder.get();
        return new Runnable() {
            @Override
            public void run() {
                new Runnable() {
                    @Override
                    public void run() {
                        Holder.consume(infra);
                    }
                }.run();
            }
        };
    }
}
