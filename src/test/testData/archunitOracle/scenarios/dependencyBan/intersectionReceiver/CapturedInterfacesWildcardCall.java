package com.example.domain;

import com.example.shared.PortBox;
import com.example.shared.SharedApi;

// The same two interfaces with the wildcard and the type parameter bound swapped; javac records SharedApi.
public class CapturedInterfacesWildcardCall {
    void use(PortBox<? extends SharedApi> box) {
        box.get().call();
    }
}
