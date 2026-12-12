package com.example;

class CapturedReceivers {
    static class Root {
        int count;

        void run() {
        }
    }

    static class RootBase extends Root {
    }

    interface Port {
    }

    interface Api {
        void call();
    }

    interface SubApi extends Api {
    }

    interface SubPort extends Port {
    }

    interface Lone {
        void lone();
    }

    static class Box<T extends RootBase> {
        T get() {
            return null;
        }
    }

    static class PortBox<T extends Port> {
        T get() {
            return null;
        }
    }

    static class ApiBox<T extends SubApi> {
        T get() {
            return null;
        }
    }

    static class LoneBox<T extends SubApi & Lone> {
        T get() {
            return null;
        }
    }

    void classFromTypeParameter(Box<? extends Port> box) {
        box.get().run();
        box.get().count++;
    }

    void classFromWildcard(PortBox<? extends RootBase> box) {
        box.get().run();
    }

    void interfacesWithLongerPathFromTypeParameter(ApiBox<? extends Port> box) {
        box.get().call();
    }

    void interfacesWithLongerPathFromWildcard(PortBox<? extends SubApi> box) {
        box.get().call();
    }

    void firstBoundWithoutTheMember(Box<? extends SubApi> box) {
        box.get().call();
    }

    void interfacesOnPathsOfTheSameLength(ApiBox<? extends SubPort> box) {
        box.get().call();
    }

    void neitherTiedInterfaceHasTheMember(LoneBox<? extends SubPort> box) {
        box.get().lone();
    }
}
