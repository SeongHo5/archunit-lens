package com.example.domain;

import com.example.shared.Both;
import com.example.shared.MultiBox;

// The wildcard bound Both is a subtype of the declared bound, so it is the bound, and javac records Both.
public class ExtendsSubtypeCaptureCall {
    void use(MultiBox<? extends Both> box) {
        box.get().call();
    }
}
