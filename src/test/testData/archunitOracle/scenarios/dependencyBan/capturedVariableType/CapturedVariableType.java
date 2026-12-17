package com.example.domain;

import com.example.shared.Holder;

public class CapturedVariableType {
    Runnable task() {
        var infra = Holder.get();
        return new Runnable() {
            @Override
            public void run() {
                Holder.consume(infra);
            }
        };
    }
}
