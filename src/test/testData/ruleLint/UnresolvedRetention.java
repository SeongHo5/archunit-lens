package com.example.lint;

// Neither Retention nor SOURCE is imported, so the retention of this annotation does not resolve.
@Retention(SOURCE)
public @interface UnresolvedRetention {
}
