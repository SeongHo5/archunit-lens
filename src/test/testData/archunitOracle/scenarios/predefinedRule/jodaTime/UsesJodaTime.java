package com.example.time;

import org.joda.time.DateTime;
import org.joda.time.IllegalInstantException;

import java.util.List;

class JodaField {
    private DateTime created;
}

class JodaCall {
    long now() {
        return DateTime.now().getMillis();
    }
}

class JodaTypeArgument {
    List<DateTime> history() {
        return null;
    }
}

class JodaArray {
    private DateTime[] times;
}

class JodaSubclass extends IllegalInstantException {
}

// A dependency from ArchUnit 1.5.0 on, see archunit-version-dependent.txt.
class JodaCatchClause {
    void parse() {
        try {
            Runnable parser = Runtime.getRuntime()::gc;
            parser.run();
        } catch (IllegalInstantException e) {
            throw new IllegalStateException();
        }
    }
}
