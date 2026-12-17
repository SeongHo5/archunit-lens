package com.example.shared;

import com.example.infrastructure.Infra;
import com.example.infrastructure.InfraSupport;

public final class Bridging {
    private Bridging() {
    }

    public interface Sink<T extends Infra> {
        void accept(T value);
    }

    public interface Plain<T> {
        void accept(T value);
    }

    public interface Task<T, E extends InfraSupport.Failure> {
        void run(T input) throws E;
    }

    public static class SubInfra extends Infra {
    }

    public static class SubFailure extends InfraSupport.Failure {
    }

    public static class SubInfraSink {
        public void accept(SubInfra value) {
        }
    }

    public static class Factory {
        public Infra make() {
            return null;
        }
    }
}
