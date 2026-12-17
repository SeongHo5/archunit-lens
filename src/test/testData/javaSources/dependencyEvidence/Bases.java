package com.example.shared;

import com.example.infrastructure.Infra;

public final class Bases {
    private Bases() {
    }

    public static class InfraTaking {
        public InfraTaking(Infra infra) {
        }
    }

    public static class ObjectTaking {
        public ObjectTaking(Object value) {
        }
    }

    public static class Generic<T extends Infra> {
        public Generic(T value) {
        }
    }
}
