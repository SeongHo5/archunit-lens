package com.example.app;
enum ModeService { PLAIN }
record PointService(int x, int y) { }
record CompactService(int z) { CompactService { } public int z() { return 0; } }
record WrittenService(int unread) { WrittenService(int unread) { this.unread = unread; } public int unread() { return 0; } }
class FieldService {
    static final int MAX = 1;
    static final String NAME = "name";
    static final Object LOCK = new Object();
    static int next = 1;
    final int first = 1;
    int plain;
}
interface ConstantService { int MIN = 1; Object MONITOR = new Object(); }
