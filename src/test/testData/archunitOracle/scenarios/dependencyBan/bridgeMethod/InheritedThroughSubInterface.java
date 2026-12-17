package com.example.domain;

import com.example.shared.SharedSinkBase;
import com.example.shared.SubSink;

// Sink.accept reaches the class through SubSink; javac writes the bridge method accept(InfraThing) as for
// InheritedBridge.
public class InheritedThroughSubInterface extends SharedSinkBase implements SubSink {
}
