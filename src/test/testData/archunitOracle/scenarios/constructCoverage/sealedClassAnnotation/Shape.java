package com.example.model;

import com.example.annotations.Marker;

@Marker
public sealed interface Shape permits Circle, Square {
}
