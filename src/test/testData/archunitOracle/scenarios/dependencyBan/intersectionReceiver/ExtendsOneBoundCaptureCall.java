package com.example.domain;

import com.example.shared.Api;
import com.example.shared.SubApiBox;

// The declared bound InfraSubApi is a subtype of the wildcard bound Api, so it is the bound, and javac records
// InfraSubApi.
public class ExtendsOneBoundCaptureCall {
    void use(SubApiBox<? extends Api> box) {
        box.get().call();
    }
}
