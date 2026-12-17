package com.example.domain;

import com.example.shared.InfraFirstBox;
import com.example.shared.SharedPort;

// The declared bound InfraSubApi & SharedPort is a subtype of the wildcard bound and keeps its order, so javac
// records InfraSubApi.
public class InfraFirstExtendsCaptureCall {
    void use(InfraFirstBox<? extends SharedPort> box) {
        box.get().call();
    }
}
