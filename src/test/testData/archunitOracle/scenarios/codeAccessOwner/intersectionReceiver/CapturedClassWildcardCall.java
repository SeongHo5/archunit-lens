package com.example.access;

// The class comes from the wildcard here and the interface from the type parameter; javac records RootBase.
public class CapturedClassWildcardCall {
    void use(PortBox<? extends RootBase> box) {
        box.get().run();
    }
}
