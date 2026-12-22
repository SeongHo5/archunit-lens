package org.springframework.data.domain;
public class PageImpl<T> {
    public PageImpl(java.util.List<T> items) {}
    public PageImpl(java.util.List<T> items, org.springframework.data.domain.Pageable pageable) {}
    public PageImpl(
            java.util.List<T> items,
            org.springframework.data.domain.Pageable pageable,
            long total) {}
}
