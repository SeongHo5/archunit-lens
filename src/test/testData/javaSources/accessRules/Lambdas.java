package com.example.app;
import java.util.function.Consumer;
interface Lambdas {
    interface Api { void call(); }
    interface SubApi extends Api { }
    static Object cast(Object value) { return (Api & SubApi) value; }
    static Consumer<SubApi> choose(int mode) {
        return switch (mode) {
            case 0 -> api -> api.call();
            default -> null;
        };
    }
    static void unresolved() { missing.call(); Runnable reference = Missing::call; }
}
