package com.example.shared;

import com.example.infrastructure.InfraThing;

public interface Sink<T extends InfraThing> {
    void accept(T thing);
}
