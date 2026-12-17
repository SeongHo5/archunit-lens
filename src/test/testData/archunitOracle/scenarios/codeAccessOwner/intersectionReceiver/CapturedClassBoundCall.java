package com.example.access;

// javac bounds the captured wildcard by RootBase & Port, class first, and records RootBase as the owner of run().
public class CapturedClassBoundCall {
    void use(Box<? extends Port> box) {
        box.get().run();
    }
}
