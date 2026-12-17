package com.example.shared;

import com.example.infrastructure.InfraFailure;

public interface Task<T, E extends InfraFailure> {
    void run(T input) throws E;
}
