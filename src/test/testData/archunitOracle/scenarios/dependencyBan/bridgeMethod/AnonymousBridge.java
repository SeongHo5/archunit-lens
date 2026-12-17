package com.example.domain;

import com.example.shared.SharedThing;
import com.example.shared.Sink;

// The bridge method belongs to the anonymous class, not to the class that creates it.
public class AnonymousBridge {
    Sink<SharedThing> sink() {
        return new Sink<SharedThing>() {
            @Override
            public void accept(SharedThing thing) {
            }
        };
    }
}
