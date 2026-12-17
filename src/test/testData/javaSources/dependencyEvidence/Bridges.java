package com.example.domain;

import com.example.shared.Bridging.Factory;
import com.example.shared.Bridging.Plain;
import com.example.shared.Bridging.Sink;
import com.example.shared.Bridging.SubFailure;
import com.example.shared.Bridging.SubInfra;
import com.example.shared.Bridging.Task;

class Bridges implements Sink<SubInfra> {
    // The bridge method accept(Infra) takes the erased bound of the type parameter of Sink.
    @Override
    public void accept(SubInfra value) {
    }

    // An overload overrides nothing, so javac writes no bridge method for it.
    public void accept(String text) {
    }

    static class Covariant extends Factory {
        // The bridge method make() returns Infra, the return type of Factory.make().
        @Override
        public SubInfra make() {
            return null;
        }
    }

    static class Throwing implements Task<String, SubFailure> {
        // The bridge method run(Object) throws the erased bound of the exception type parameter of Task.
        @Override
        public void run(String input) throws SubFailure {
        }
    }

    static class ToObject implements Plain<SubInfra> {
        // The bridge method accept(Object) takes java.lang.Object.
        @Override
        public void accept(SubInfra ignored) {
        }
    }
}
