package com.example.domain;

import com.example.shared.Both;
import com.example.shared.MultiBox;

// The capture of ? super keeps the declared bound in its order too.
public class SuperCaptureCall {
    void use(MultiBox<? super Both> box) {
        box.get().call();
    }
}
