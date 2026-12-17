package com.example.domain;

import com.example.shared.Ports;

// Positive control: a method that InfraPort declares has InfraPort as owner for every javac.
public class HandleOnInfraPort {
    void use() {
        Ports.port().handle();
    }
}
