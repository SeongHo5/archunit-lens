package com.example.app;
class Rows {
    static Object anonymous() { return new Object() { }; }
    static Object local() { class Row { Object part() { return new Object() { }; } } return new Row(); }
    com.example.infra.OldRepository control;
}
