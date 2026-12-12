package com.example.repo;

public class Outer {
    public interface NestedRepository extends BaseRepository {
    }

    public static class StaticNestedRepository {
    }

    public class InnerRepository {
    }

    public enum StatusRepository {
        ACTIVE
    }

    void method() {
        class LocalRepository {
        }
        new LocalRepository();
        Runnable anonymous = new Runnable() {
            @Override
            public void run() {
            }
        };
        anonymous.run();
    }
}
