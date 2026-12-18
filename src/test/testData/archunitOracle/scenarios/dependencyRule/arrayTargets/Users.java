package com.example.app;

import com.example.infra.FooAdapter;
import com.example.infra.Outer;
import com.example.infra.Plain;

interface ReturnsAdapters {
    FooAdapter[] adapters();
}

interface ReturnsPlainMatrix {
    Plain[][] matrix();
}

interface ReturnsNested {
    Outer.Nested[] nested();
}

interface ReturnsIntMatrix {
    int[][] numbers();
}

// A package-private element: its array is package-private too.
class Hidden {
}

interface ReturnsHidden {
    Hidden[] hidden();
}

interface ReturnsPlain {
    Plain plain();
}
