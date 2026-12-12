package com.example.domain;

import com.example.shared.Holder;

public class BoundMethodReference {
    Runnable task() {
        return Holder.get()::doIt;
    }
}
