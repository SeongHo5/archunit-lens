package com.example.app;
class Rows {
    static Object anonymous() { return new Object() { }; }
    static Object local() { class Row { } return new Row(); }
    com.example.infra.Infra control;
}
