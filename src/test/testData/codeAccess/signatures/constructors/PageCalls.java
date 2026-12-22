package com.example;

class PageCalls {
    void inspect(
            java.util.List<java.lang.String> items,
            org.springframework.data.domain.Pageable pageable) {
        new org.springframework.data.domain.PageImpl<java.lang.String>(items);
        new org.springframework.data.domain.PageImpl<java.lang.String>(items, pageable, 1L);
        new org.springframework.data.domain.PageImpl<java.lang.String>(items, pageable);
        new CustomPageImpl<java.lang.String>(items);
        PageFactory.create(items);
        new org.springframework.data.domain.PageImpl<java.lang.String>(items) {};
        new com.other.PageImpl<java.lang.String>(items);
        new missing.PageImpl<java.lang.String>(items);
    }
}

class PageFactory {
    static <T> org.springframework.data.domain.PageImpl<T> create(java.util.List<T> items) {
        return null;
    }
}
