package com.example.lint;

public interface Api {
    static Api create() {
        return new ApiImpl();
    }

    void run();
}
