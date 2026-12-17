package com.example.domain;

import com.example.shared.Box;
import com.example.shared.SharedApi;

// The first bound SharedBase does not have call(), so javac casts the receiver to InfraApi and records InfraApi.
public class CapturedCastCall {
    void use(Box<? extends SharedApi> box) {
        box.get().call();
    }
}
