package com.example.local;

import com.example.annotations.Marker;

public class LocalAnnotated {
    private LocalAnnotated() {
    }

    void make() {
        class Step {
            @Marker
            Step() {
            }
        }
    }
}
