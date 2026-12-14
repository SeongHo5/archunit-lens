package com.example.domain;

import com.example.shared.Factory;

// The first bound InfraPort is a SharedPort, so javac records InfraPort as the owner of ping().
public class FirstBoundSubtypeCall {
    void use() {
        Factory.makePort().ping();
    }
}
