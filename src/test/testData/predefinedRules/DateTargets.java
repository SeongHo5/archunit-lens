package com.example.service;

import java.time.LocalDate;
import java.util.GregorianCalendar;
import org.joda.time.DateTime;
import org.joda.time.format.DateTimeFormatter;

public class DateTargets {
    private DateTime jodaTime;

    private DateTimeFormatter jodaSubpackage;

    private java.util.Date utilDate;

    private java.sql.Date[] sqlDates;

    private GregorianCalendar subclassOfCalendar;

    private LocalDate javaTime;
}
