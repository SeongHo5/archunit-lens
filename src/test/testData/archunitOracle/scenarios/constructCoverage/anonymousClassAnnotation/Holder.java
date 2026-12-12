package com.example.model;

import com.example.annotations.Marker;

@Marker
public class Holder {
    Runnable task() {
        return new Runnable() {
            @Override
            public void run() {
            }
        };
    }
}
