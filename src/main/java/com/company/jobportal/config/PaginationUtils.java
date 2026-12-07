package com.company.jobportal.config;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public final class PaginationUtils {

    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    private PaginationUtils() {
    }

    public static Pageable toPageable(Integer page, Integer size) {
        int resolvedPage = page != null ? page : DEFAULT_PAGE;
        int resolvedSize = size != null ? size : DEFAULT_SIZE;
        if (resolvedPage < 0) {
            throw new IllegalArgumentException("Page index must not be negative");
        }
        if (resolvedSize < 1) {
            throw new IllegalArgumentException("Page size must be at least 1");
        }
        int clampedSize = Math.min(resolvedSize, MAX_SIZE);
        return PageRequest.of(resolvedPage, clampedSize);
    }

    public static Pageable toPageable(Integer page, Integer size, Sort sort) {
        Pageable base = toPageable(page, size);
        return PageRequest.of(base.getPageNumber(), base.getPageSize(), sort);
    }
}
