package com.example.suppression.imported;

import com.example.forbidden.Api;

// The import lies outside the class, so the annotation on the class does not reach it.
@SuppressWarnings("ArchUnitLens")
class ImportTarget {
    Api field;
    com.example.forbidden.Api qualified;
}
