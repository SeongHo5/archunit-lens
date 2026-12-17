package com.example.api;

import com.example.annotations.Legacy;

public interface OldApi {
    @Legacy
    void stale();

    void current();
}
