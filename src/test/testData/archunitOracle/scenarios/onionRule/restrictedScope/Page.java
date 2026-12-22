package com.example.app.web;

import com.example.app.model.Item;
import com.example.app.tools.CodeOnly;
import com.example.app.tools.Exporter;

interface Page {
    Item item();

    Exporter exporter();

    CodeOnly codeOnly();
}
