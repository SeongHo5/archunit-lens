package com.example.app;
import com.example.infra.*;
import java.util.function.Consumer;
interface Hashes {
    interface Api { void call(); }
    interface SubApi extends Api { }
    static int hash(Port port) { Infra.run(); return port.hashCode(); }
    static Object cast(Object value) { return (Api & SubApi) value; }
    static Consumer<SubApi> choose(int mode) {
        return switch (mode) {
            case 0 -> api -> api.call();
            default -> null;
        };
    }
}
