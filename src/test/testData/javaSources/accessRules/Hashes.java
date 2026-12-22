package com.example.app;
import com.example.infra.*;
interface Hashes {
    static int hash(Port port) {
        Infra.run();
        return port.hashCode();
    }
}
