package com.example.access;

// A field read through the same receiver records RootBase.
public class CapturedClassBoundFieldRead {
    int use(Box<? extends Port> box) {
        return box.get().count;
    }
}
