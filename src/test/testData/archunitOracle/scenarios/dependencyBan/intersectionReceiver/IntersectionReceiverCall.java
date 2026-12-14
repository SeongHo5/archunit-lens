package com.example.domain;

import com.example.shared.Factory;

// The erased receiver InfraBase is not a SharedPort, so javac casts it to SharedPort and records SharedPort as the
// owner of ping().
public class IntersectionReceiverCall {
    void use() {
        Factory.make().ping();
    }
}
