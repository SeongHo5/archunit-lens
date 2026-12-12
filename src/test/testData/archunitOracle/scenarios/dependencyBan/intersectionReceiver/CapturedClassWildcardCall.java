package com.example.domain;

import com.example.shared.PortBox;
import com.example.shared.SharedBase;

// The class comes from the wildcard here and the interface from the type parameter; javac records SharedBase.
public class CapturedClassWildcardCall {
    void use(PortBox<? extends SharedBase> box) {
        box.get().run();
    }
}
