package com.example.app.service;

import com.example.app.data.Table;

// No class names it, so ArchUnit does not know it.
interface Unreferenced {
    Table table();
}
