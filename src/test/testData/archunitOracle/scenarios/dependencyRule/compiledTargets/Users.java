package com.example.app;

import com.example.infra.Port;
import java.util.Locale;
import javax.lang.model.element.Modifier;

// An enum of the JDK whose constant bodies implement its abstract method, so javac marks it abstract.
interface ReturnsIsoCountryCode {
    Locale.IsoCountryCode code();
}

// An enum of the JDK with a constant body that implements no abstract method: neither abstract nor final.
interface ReturnsModifier {
    Modifier modifier();
}

interface ReturnsString {
    String text();
}

interface ReturnsPort {
    Port port();
}
