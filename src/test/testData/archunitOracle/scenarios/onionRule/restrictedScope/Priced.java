package com.example.app.model;

import com.example.app.service.Prices;

// Accesses a class that is not imported, so ArchUnit does not check who accesses it.
public interface Priced {
    Prices prices();
}
