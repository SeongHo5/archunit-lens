package com.example.access;

// The static field read through such a receiver is owned by Port.
public class IntersectionFieldRead {
    <T extends Base & Port> int use(T target) {
        return target.NAMES.size();
    }
}
