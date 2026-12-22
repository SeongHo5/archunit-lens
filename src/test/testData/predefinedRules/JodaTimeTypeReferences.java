package com.example.service;

import java.util.List;
import org.joda.time.DateTime;

public class JodaTimeTypeReferences {
    private List<DateTime> times;

    boolean isTime(Object candidate) {
        return candidate instanceof DateTime;
    }
}
