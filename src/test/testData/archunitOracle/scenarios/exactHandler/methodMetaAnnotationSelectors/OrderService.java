package com.example.service;

import com.example.annotations.Audited;
import com.example.annotations.Internal;
import com.example.annotations.Legacy;

public class OrderService {
    @Internal
    public OrderService() {
    }

    @Internal
    public void place() {
    }

    @Legacy
    public static void archive() {
    }

    public void cancel() {
    }

    @Audited
    @Legacy
    public void audit() {
    }
}
