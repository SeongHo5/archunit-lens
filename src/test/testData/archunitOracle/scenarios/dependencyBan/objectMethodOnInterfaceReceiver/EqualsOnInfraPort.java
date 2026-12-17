package com.example.domain;

import com.example.shared.Ports;

// Names no infrastructure type: the only path to InfraPort is the owner javac records for equals.
public class EqualsOnInfraPort {
    boolean same(Object other) {
        return Ports.port().equals(other);
    }
}
