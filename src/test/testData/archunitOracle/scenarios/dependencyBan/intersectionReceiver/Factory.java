package com.example.shared;

import com.example.infrastructure.InfraBase;
import com.example.infrastructure.InfraPort;

public class Factory {
    public static <T extends InfraBase & SharedPort> T make() {
        return null;
    }

    public static <T extends InfraPort & OtherPort> T makePort() {
        return null;
    }
}
