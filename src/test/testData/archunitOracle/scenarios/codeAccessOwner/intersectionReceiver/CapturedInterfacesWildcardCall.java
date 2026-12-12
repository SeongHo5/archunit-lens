package com.example.access;

// The same two interfaces with the wildcard and the type parameter bound swapped; javac records SubApi.
public class CapturedInterfacesWildcardCall {
    void use(PortBox<? extends SubApi> box) {
        box.get().call();
    }
}
