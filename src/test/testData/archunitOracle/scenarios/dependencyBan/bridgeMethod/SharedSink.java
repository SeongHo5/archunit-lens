package com.example.domain;

import com.example.shared.SharedThing;
import com.example.shared.Sink;

// An interface that narrows the parameter of a method it inherits gets a default bridge method.
public interface SharedSink extends Sink<SharedThing> {
    @Override
    void accept(SharedThing thing);
}
