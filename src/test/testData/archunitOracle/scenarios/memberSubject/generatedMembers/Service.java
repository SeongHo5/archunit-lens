package com.example.generated;

public class Service {
    private int state;

    public static class Reader {
        public int read(Service service) {
            return service.state;
        }
    }
}
