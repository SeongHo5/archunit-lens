package com.example;

class IntersectionSources {
    interface Port {
    }

    interface Other {
    }

    interface Api {
        void call();
    }

    interface SubApi extends Api {
    }

    interface Both extends Port, SubApi {
    }

    static class Base {
    }

    static class MultiBox<T extends Port & SubApi> {
        T get() {
            return null;
        }
    }

    static class SubApiFirstBox<T extends SubApi & Port> {
        T get() {
            return null;
        }
    }

    static class TriBox<T extends Port & Other & SubApi> {
        T get() {
            return null;
        }
    }

    static <T extends Port & SubApi> T inferred() {
        return null;
    }

    void cast(Object value) {
        ((Port & SubApi) value).call();
    }

    void castSubApiFirst(Object value) {
        ((SubApi & Port) value).call();
    }

    void castClassFirst(Object value) {
        ((Base & SubApi) value).call();
    }

    void castThree(Object value) {
        ((Port & Other & SubApi) value).call();
    }

    void castThroughVar(Object value) {
        var both = (Port & SubApi) value;
        both.call();
    }

    void unbounded(MultiBox<?> box) {
        box.get().call();
    }

    void lowerBounded(MultiBox<? super Both> box) {
        box.get().call();
    }

    void declaredBelowWildcard(MultiBox<? extends Port> box) {
        box.get().call();
    }

    void declaredBelowWildcardSecond(SubApiFirstBox<? extends Port> box) {
        box.get().call();
    }

    void wildcardBelowDeclared(MultiBox<? extends Both> box) {
        box.get().call();
    }

    void threeDeclared(TriBox<?> box) {
        box.get().call();
    }

    void inferredInterfaces() {
        inferred().call();
    }
}
