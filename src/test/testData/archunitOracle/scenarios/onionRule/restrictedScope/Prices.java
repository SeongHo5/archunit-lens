package com.example.app.service;

import com.example.app.data.Table;
import com.example.app.model.Item;

// Not imported, but an imported class refers to it, so its access to the adapter is reported.
public interface Prices {
    Item item();

    Table table();
}
