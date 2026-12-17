package com.example.model;

import com.example.annotations.Marker;

@Marker
public class Holder {
    void make() {
        class Step {
        }
        @Marker
        class Tagged {
        }
    }
}
