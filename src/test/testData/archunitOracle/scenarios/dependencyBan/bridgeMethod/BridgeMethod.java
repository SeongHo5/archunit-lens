package com.example.domain;

import com.example.shared.SharedThing;
import com.example.shared.Sink;

public class BridgeMethod implements Sink<SharedThing> {
    @Override
    public void accept(SharedThing thing) {
    }
}
