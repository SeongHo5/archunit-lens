package com.example.app.model;

import com.example.app.data.Table;

public interface Stored {
    interface Entry {
        Table table();
    }
}
