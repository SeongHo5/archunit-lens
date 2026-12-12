package com.example.access;

// The first bound PortBase is a Port, so javac records PortBase as the owner.
public class FirstBoundSubtypeCall {
    void use() {
        Factory.makePortBase().ping();
    }
}
