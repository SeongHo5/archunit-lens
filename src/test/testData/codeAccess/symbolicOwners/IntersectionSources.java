package com.example;

class IntersectionSources {
    interface Port {
    }

    interface Other {
    }

    interface Api {
        void call();

        default void callAll(String... names) {
        }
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

    static <T> void each(T value, java.util.function.Consumer<T> action) {
    }

    static <T> void later(T value, java.util.function.Supplier<java.util.function.Consumer<T>> action) {
    }

    void lambdaArgument(Object value) {
        each((Api & SubApi) value, p -> p.call());
    }

    void lambdaReturnedByLambda(Object value) {
        var both = (Api & SubApi) value;
        later(both, () -> {
            return p -> p.call();
        });
    }

    java.util.function.Consumer<SubApi> lambdaReturnedByMethod() {
        return p -> p.call();
    }

    // IntelliJ reports the lambda parameter type as incompatible here, although javac compiles it.
    void lambdaOfSwitchRule(Object value, int k) {
        var both = (Api & SubApi) value;
        later(both, () -> switch (k) {
            default -> p -> p.call();
        });
    }

    // IntelliJ reports the lambda parameter type as incompatible here, although javac compiles it.
    void lambdaYielded(Object value, int k) {
        var both = (Api & SubApi) value;
        later(both, () -> switch (k) {
            default -> {
                yield p -> p.call();
            }
        });
    }

    void lambdaOfSwitchRuleWithDeclaredType(int k) {
        java.util.function.Consumer<SubApi> action = switch (k) {
            default -> p -> p.call();
        };
    }

    java.util.function.Consumer<String> varargsReference(Object value) {
        var both = (Api & SubApi) value;
        return both::callAll;
    }

    Runnable plainReference(Object value) {
        var both = (Api & SubApi) value;
        return both::call;
    }

    Object arrayClone(Object value) {
        var all = arr((Api & SubApi) value);
        return all.clone();
    }

    Object arrayCloneOfOneBound(Object value) {
        var all = arr((SubApi) value);
        return all.clone();
    }

    java.util.function.Supplier<Object> arrayCloneReference(Object value) {
        var all = arr((Api & SubApi) value);
        return all::clone;
    }

    void unboundVarargsReference(Object value) {
        each((Api & SubApi) value, SubApi::callAll);
    }

    void unboundVarargsReferenceOfOneBound(Object value) {
        each((SubApi) value, SubApi::callAll);
    }
}
