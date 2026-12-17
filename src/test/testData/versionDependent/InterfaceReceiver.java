package com.example.access;

public class InterfaceReceiver {
    String describe(Runnable task) {
        task.run();
        return task.toString();
    }
}
