package com.example.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

// A plain domain class: own package, itself, the JDK, primitives, and arrays, in every kind of code.
public class Order implements Comparable<Order>, java.io.Serializable {
    private static final int LIMIT = 10;
    private static int counter;
    private final Long id;
    private final List<Line> lines = new ArrayList<>();
    private final Map<String, List<? extends Number>> notes = new HashMap<>();
    private Status status = Status.OPEN;
    private int[] codes = {1, 2, 3};
    private String[][] grid = new String[2][];

    public Order(Long id) {
        this.id = Objects.requireNonNull(id);
        counter++;
    }

    public Optional<Line> first() {
        return lines.stream().filter(line -> line.quantity() > 0).findFirst();
    }

    public BigDecimal total() {
        return lines.stream().map(Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public void add(Line line) {
        if (line == null || lines.size() > LIMIT) {
            throw new IllegalArgumentException("order " + id + line);
        }
        lines.add(line);
    }

    public int count() {
        int sum = 0;
        for (Line line : lines) {
            sum += line.quantity();
        }
        for (int code : codes) {
            sum += code;
        }
        return sum;
    }

    public String describe() {
        switch (status) {
            case OPEN:
                return "open";
            default:
                return "closed";
        }
    }

    public Integer box(int value) {
        Integer boxed = value;
        assert boxed > 0 : "negative";
        return boxed + 1;
    }

    public <T extends Comparable<T>> T max(Collection<? extends T> all) {
        return all.stream().max(Comparator.naturalOrder()).orElseThrow();
    }

    public Object[] copy() {
        return grid.clone();
    }

    public Class<?> type() {
        return int.class;
    }

    public Supplier<Order> again() {
        return () -> new Order(id);
    }

    public Function<Long, Order> factory() {
        return Order::new;
    }

    public Runnable close() {
        return new Runnable() {
            @Override
            public void run() {
                status = Status.CLOSED;
            }
        };
    }

    public void read(java.nio.file.Path path) throws java.io.IOException {
        try (var reader = java.nio.file.Files.newBufferedReader(path)) {
            reader.readLine();
        } catch (java.io.UncheckedIOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public int compareTo(Order other) {
        return id.compareTo(other.id);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Order && Objects.equals(id, ((Order) other).id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    class Cursor implements Iterator<Line> {
        private int at;

        @Override
        public boolean hasNext() {
            return at < lines.size();
        }

        @Override
        public Line next() {
            return lines.get(at++);
        }
    }
}
