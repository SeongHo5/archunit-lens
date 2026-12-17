package com.example.suppression.imported;

import com.example.forbidden.Api;

// The import gets no warning, because ArchUnit does not see it; the field types are suppressed.
@SuppressWarnings("ArchUnitLens")
class ImportTarget {
    Api field;
    com.example.forbidden.Api qualified;
}

class ImportControl {
    Api field;
}
