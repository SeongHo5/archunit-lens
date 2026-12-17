package com.example.domain;

import com.example.shared.AbstractSink;
import com.example.shared.SharedThing;
import com.example.shared.Sink;

// Control: AbstractSink already holds the bridge method accept(InfraThing), so javac writes none into this class.
public abstract class BridgedSuperclass extends AbstractSink implements Sink<SharedThing> {
}
