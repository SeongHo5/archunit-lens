package com.example.model;

// Control: an ordinary class calls Object.<init>().
public class Records {
    // The implicit canonical constructor calls Record.<init>().
    public record Point(int x, int y) {
    }

    // The compact canonical constructor calls Record.<init>().
    public record Compact(int x) {
        public Compact {
        }
    }

    // The explicit canonical constructor calls Record.<init>().
    public record Explicit(int x) {
        public Explicit(int x) {
            this.x = x;
        }
    }

    // The other constructor delegates with this(...); the implicit canonical constructor calls Record.<init>().
    public record Delegating(int x) {
        public Delegating() {
            this(0);
        }
    }
}
