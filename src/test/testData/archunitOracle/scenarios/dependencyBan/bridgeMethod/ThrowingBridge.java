package com.example.domain;

import com.example.shared.SharedFailure;
import com.example.shared.Task;

// The bridge method run(Object) throws the erased exception type of Task.run, InfraFailure.
public class ThrowingBridge implements Task<String, SharedFailure> {
    @Override
    public void run(String input) throws SharedFailure {
    }
}
