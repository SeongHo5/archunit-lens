package com.example.time;

import java.sql.Connection;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.GregorianCalendar;
import java.util.TimeZone;

class JavaTime {
    private LocalDate day;
}

// The rule names five classes, not what extends them: a call of a GregorianCalendar is recorded on that class.
class SubclassOfCalendar {
    ZonedDateTime convert() {
        GregorianCalendar calendar = new GregorianCalendar();
        calendar.setLenient(false);
        return calendar.toZonedDateTime();
    }
}

class OtherUtilAndSqlClasses {
    private TimeZone zone;
    private Connection connection;
}

// A class of the project with the simple name of a legacy one.
class SameSimpleName {
    private com.example.calendar.Date date;
}
