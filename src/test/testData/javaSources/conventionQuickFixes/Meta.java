package com.example.fixes.meta;

import com.example.fixes.Audited;
import com.example.fixes.Logged;
import com.example.fixes.Marker;

@Audited
@Marker
@Logged
class Twice {}

@Marker
class Plain {}
