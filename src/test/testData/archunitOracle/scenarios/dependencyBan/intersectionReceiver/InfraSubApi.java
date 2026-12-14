package com.example.infrastructure;

import com.example.shared.Api;

public interface InfraSubApi extends Api {
    void sub();

    default void subAll(String... names) {
    }
}
