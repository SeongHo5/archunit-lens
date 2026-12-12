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

    static class ApiBox<T extends SubApi> {
        T get() {
            return null;
        }
    }

    static class ValueBox<T> {
        ValueBox(T value) {
        }

        T get() {
            return null;
        }
    }

    static <T> T id(T value) {
        return value;
    }

    void declaredBelowOneWildcard(ApiBox<? extends Api> box) {
        box.get().call();
    }

    void explicitTypeArgument() {
        IntersectionSources.<Both>inferred().call();
    }

    void inferredFromArgument(Object value) {
        id((Port & SubApi) value).call();
    }

    void inferredThroughOptional(Object value) {
        java.util.Optional.of((Port & SubApi) value).get().call();
    }

    void inferredThroughDiamond(Object value) {
        new ValueBox<>((Port & SubApi) value).get().call();
    }

    void lambdaParameter(Object value) {
        java.util.stream.Stream.of((Port & SubApi) value).forEach(each -> each.call());
    }

    void redundantCast(Object value) {
        ((Api & SubApi) value).call();
    }

    void redundantCastSubApiFirst(Object value) {
        ((SubApi & Api) value).call();
    }

    void redundantInferred(Object value) {
        id((Api & SubApi) value).call();
    }

    void redundantThroughVar(Object value) {
        var both = (Api & SubApi) value;
        both.call();
    }

    static class ItemsBox<T> {
        final T[] items;

        @SafeVarargs
        ItemsBox(T... items) {
            this.items = items;
        }
    }

    static <T> T[] arr(T value) {
        return null;
    }

    void arrayElement(Object value) {
        var both = (Api & SubApi) value;
        arr(both)[0].call();
    }

    void assignment(Object value) {
        var both = (Api & SubApi) value;
        (both = both).call();
    }

    void arrayField(Object value) {
        var both = (Api & SubApi) value;
        var box = new ItemsBox<>(both);
        box.items[0].call();
    }

    void declaredVariable(Object value) {
        SubApi declared = (Api & SubApi) value;
        declared.call();
    }
}
