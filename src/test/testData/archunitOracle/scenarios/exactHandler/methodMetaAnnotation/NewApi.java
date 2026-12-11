package com.example.api;

import com.example.annotations.PlainMarker;

public interface NewApi {
    @PlainMarker
    void marked();

    void unmarked();
}
