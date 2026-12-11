import com.example.enums.Level;
import java.util.concurrent.TimeUnit;

import static com.example.enums.Level.DEBUG;
import static java.util.concurrent.TimeUnit.SECONDS;

@interface Marker { Level level(); }

class EnumReads {
    Object[] reads() {
        return new Object[] { Level.DEBUG, DEBUG, TimeUnit.SECONDS, SECONDS };
    }

    @Marker(level = Level.DEBUG)
    int inertUses(Level level) {
        switch (level) {
            case DEBUG:
                return 1;
            default:
                return 0;
        }
    }

    int arrowSwitch(Level level) {
        return switch (level) {
            case DEBUG -> 1;
            case INFO -> Level.DEBUG.ordinal();
        };
    }

    Object[] constants() {
        return new Object[] { Integer.MAX_VALUE, Level.LIMIT, Level.LABEL };
    }

    void writes() {
        Level.counter = 2;
        Level.counter++;
    }
}
