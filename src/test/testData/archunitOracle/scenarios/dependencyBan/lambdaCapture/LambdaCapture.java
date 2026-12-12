package com.example.domain;

import com.example.infrastructure.Infra;
import com.example.shared.Holder;

public class LambdaCapture {
    void use() {
        Infra infra = Holder.get();
        Runnable task = () -> Holder.consume(infra);
        task.run();
    }
}
