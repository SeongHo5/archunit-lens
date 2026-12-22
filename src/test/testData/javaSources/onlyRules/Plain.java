package com.example.app;
class Plain { }
enum Mode { ON }
record Point(int x) { }
interface Port { Plain plain(int value); }
class Named { String name; }
