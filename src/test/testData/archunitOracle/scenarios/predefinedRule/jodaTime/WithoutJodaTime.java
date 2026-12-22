package com.example.time;

import org.joda.time.DateTime;
import org.joda.time.DateTimeConstants;
import org.joda.time.format.DateTimeFormat;

import java.time.Instant;

// The predefined rule names the package org.joda.time without its subpackages.
class JodaSubpackage {
    Object formatter() {
        return DateTimeFormat.forPattern("yyyy-MM-dd");
    }
}

// javac inlines a constant, so nothing of the class that declares it is left.
class JodaConstant {
    int days(int weeks) {
        return weeks * DateTimeConstants.DAYS_PER_WEEK;
    }
}

/** Names {@link DateTime} in a comment only. */
class JodaComment {
    Instant now() {
        return Instant.now();
    }
}
