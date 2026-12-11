package com.example.model;

import com.example.annotations.Marker;

@Marker
public class Order {
    @Marker
    static class Line {
    }

    static class Note {
    }

    @Marker
    class Item {
    }

    class Memo {
    }
}
