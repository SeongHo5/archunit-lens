package com.example.priority.internal;

import com.example.priority.Marker;

// A public method and a marked field: breaks no_public_internal_methods and no_marked_fields.
public class Store {
    @Marker
    int version;

    Store() {
    }

    public void save() {
    }
}
