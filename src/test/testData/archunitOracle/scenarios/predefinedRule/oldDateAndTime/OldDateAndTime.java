package com.example.time;

import java.sql.Time;
import java.sql.Timestamp;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

class UtilDateField {
    private Date created;
}

class CalendarCall {
    void lenient() {
        Calendar.getInstance().setLenient(true);
    }
}

class SqlDateParameter {
    void store(java.sql.Date day) {
    }
}

class SqlTimeReturnType {
    Time opening() {
        return null;
    }
}

class TimestampCreation {
    Object now() {
        return new Timestamp(0L);
    }
}

class DateSubclass extends Date {
}

class DateArray {
    private Date[] days;
}

class DateTypeArgument {
    private List<Date> days;
}

class DateOfCalendar {
    long millis(java.util.GregorianCalendar calendar) {
        return calendar.getTime().getTime();
    }
}
