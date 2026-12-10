package com.example.access;

public class ObjectMethodOnInterfaceReceiver {
    String describe(Runnable task) {
        return task.toString();
    }
}
