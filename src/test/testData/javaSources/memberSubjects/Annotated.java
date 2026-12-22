package com.example.member.annotated;

import com.example.member.Audited;

public class Annotated {
    @Audited
    int audited;
    int plain;

    @Audited
    Annotated() {
    }

    Annotated(int plain) {
    }

    @Audited
    void run() {
    }

    void stop() {
    }
}
