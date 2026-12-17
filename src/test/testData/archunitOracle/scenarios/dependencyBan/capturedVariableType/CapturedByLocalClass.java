package com.example.domain;

import com.example.shared.Holder;

// A local class stores the captured variable in a synthetic field of its type, as an anonymous class does.
public class CapturedByLocalClass {
    Runnable task() {
        var infra = Holder.get();
        class Local implements Runnable {
            @Override
            public void run() {
                Holder.consume(infra);
            }
        }
        return new Local();
    }
}
