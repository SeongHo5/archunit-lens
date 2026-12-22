package com.example.time;

import com.google.inject.Inject;
import org.joda.time.DateTime;

import java.time.LocalDate;
import java.util.Date;

class LegacyAppointment {
    private Date day;
}

class JodaAppointment {
    private DateTime day;
}

class InjectedAppointment {
    @Inject
    private LocalDate day;
}

class Appointment {
    private final LocalDate day;

    @Inject
    Appointment(LocalDate day) {
        this.day = day;
    }
}
