package com.example.util;

import com.example.data.Table;

// Only a class that is not imported names it as a member type, which ArchUnit does not follow.
public interface FarAway {
    Table table();
}
