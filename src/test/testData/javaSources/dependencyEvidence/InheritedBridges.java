package com.example.selfcontained;

class InheritedBridges {
    static class SelfFailure extends Exception {
    }

    interface Throwing<T> {
        void first(T value) throws Exception;

        void second(T value) throws SelfFailure;
    }

    static class Implementations {
        public void first(String value) {
        }

        public void second(String value) {
        }
    }

    // Both bridge methods take Object and return void, and only second(Object) throws SelfFailure.
    static class Bridged extends Implementations implements Throwing<String> {
    }
}
