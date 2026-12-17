package com.example.domain;

import com.example.shared.Holder;

// The anonymous class captures a parameter of the lambda around it.
public class CapturedLambdaParameter {
    void tasks() {
        Holder.list().forEach(item -> new Runnable() {
            @Override
            public void run() {
                Holder.consume(item);
            }
        }.run());
    }
}
