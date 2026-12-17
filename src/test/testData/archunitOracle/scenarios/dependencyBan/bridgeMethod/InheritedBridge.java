package com.example.domain;

import com.example.shared.SharedSinkBase;
import com.example.shared.SharedThing;
import com.example.shared.Sink;

// The implementation of Sink.accept is inherited from SharedSinkBase, which does not implement Sink, so javac
// writes the bridge method accept(InfraThing) into InheritedBridge, which declares no method.
public class InheritedBridge extends SharedSinkBase implements Sink<SharedThing> {
}
