package com.example.access;

// The erased receiver Base is not a Port, so javac casts it and records Port as the owner.
public class IntersectionCall {
    void use() {
        Factory.make().ping();
    }
}
