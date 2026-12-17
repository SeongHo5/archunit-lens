package com.example.domain;

import com.example.shared.AbstractSink;
import com.example.shared.SharedThing;

// AbstractSink declares accept(SharedThing) and has the bridge accept(InfraThing) of Sink; javac writes the
// bridge again into DeepBridge, whose accept(SharedThing) overrides Sink.accept only through AbstractSink.
public class DeepBridge extends AbstractSink {
    @Override
    public void accept(SharedThing thing) {
    }
}
