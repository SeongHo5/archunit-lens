package com.example.app.web;

import com.example.app.core.model.Item;
import com.example.app.core.service.Prices;

public interface Page {
    Item item();

    Prices prices();
}
