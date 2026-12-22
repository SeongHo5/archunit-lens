package com.example.app;
import com.example.infra.*;
class Rows {
    void enums() { enum State { ON } }
    Object rows() {
        record Row(int x) { }
        Row[] rows = { };
        rows.clone();
        Row[][] grid = { };
        java.util.function.IntFunction<Row[]> create = Row[]::new;
        return grid.clone();
    }
    void control() { Infra.run(); }
}
