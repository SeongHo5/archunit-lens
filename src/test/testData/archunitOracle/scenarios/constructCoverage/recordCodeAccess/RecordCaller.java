package com.example.access;

public class RecordCaller {
    int read(Point point) {
        return point.x();
    }

    Point make() {
        return new Point(1, 2);
    }
}
