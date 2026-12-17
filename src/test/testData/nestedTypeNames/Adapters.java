package com.example.adapters;

import com.example.shared.Outer;

public class Adapters {
    public static class PortAdapter implements Outer.Port {
    }

    public static class BrokenAdapter {
    }

    public static class PortImplementation implements Outer.Port {
        void serve() {
        }
    }

    public interface OrderGateway {
    }
}
