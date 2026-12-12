package com.example.access;

public sealed interface Shape permits Circle {
    double area();
}
