package com.example;

import java.util.List;

class IntersectionReceivers {
    interface Port {
        List<String> NAMES = List.of();

        void ping();
    }

    interface Other {
    }

    static class Unrelated {
    }

    abstract static class PortBase implements Port {
    }

    <T extends Unrelated & Port> void intersection(T value) {
        value.ping();
        value.NAMES.size();
    }

    <T extends Unrelated & Port, U extends T> void throughTypeVariable(U value) {
        value.ping();
    }

    <T extends PortBase & Other> void firstBoundSubtype(T value) {
        value.ping();
    }

    <T extends Port> void singleBound(T value) {
        value.ping();
    }
}
