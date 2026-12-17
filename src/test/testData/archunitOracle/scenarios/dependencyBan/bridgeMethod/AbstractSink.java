package com.example.shared;

public abstract class AbstractSink implements Sink<SharedThing> {
    @Override
    public abstract void accept(SharedThing thing);
}
