package com.example.domain;

import com.example.shared.Holder;

// Control: the captured variable has the type Object, so the anonymous class does not depend on the infrastructure package.
public class CapturedObject {
    Runnable task() {
        Object value = Holder.object();
        return new Runnable() {
            @Override
            public void run() {
                Holder.consume(value);
            }
        };
    }
}
