package com.example.domain;
import com.example.infra.Infra;
import java.util.*;
import java.util.stream.Collectors;
public class Order implements Comparable<Order> {
    private final long id;
    private final List<Line> lines = new ArrayList<>();
    private Status status = Status.OPEN;
    private int[] codes = {1, 2};
    private String[][] grid = new String[1][];
    private Map<String, List<? extends Number>> notes = new HashMap<>();
    Infra infra;
    public Order(long id) { this.id = id; }
    public Order copy() { Order other = new Order(id); other.lines.addAll(lines); return other; }
    public int total() { int sum = 0; for (Line line : lines) sum += line.quantity(); return sum + codes.length; }
    public String names() { return lines.stream().map(Line::toString).collect(Collectors.joining(",")); }
    public Object[] rows() { return grid.clone(); }
    public Class<?> type() { return int.class; }
    public boolean open() { switch (status) { case OPEN: return true; default: return false; } }
    public void close() { if (status == null) throw new IllegalStateException("closed"); infra.work(); Infra.run(); }
    @Override public int compareTo(Order other) { return Long.compare(id, other.id); }
    @Override public boolean equals(Object other) { return other instanceof Order order && order.id == id; }
    @Override public int hashCode() { return Objects.hash(id, status); }
    public enum Status { OPEN, CLOSED; Status next() { return values()[ordinal() + 1]; } }
}
