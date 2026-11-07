package com.nibbank.monitor.util;

import com.nibbank.monitor.exception.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.Set;

/**
 * Validated construction of {@link PageRequest}s from untrusted query parameters.
 * Rejects negative pages, oversized pages and sort fields outside an explicit allow-list
 * (prevents 500s and sorting on sensitive / non-indexed columns).
 */
public final class PageRequests {

    public static final int MAX_PAGE_SIZE = 100;

    private PageRequests() {
    }

    public static PageRequest of(int page, int size, String sortBy, String direction, Set<String> allowedSortFields) {
        if (page < 0) {
            throw ApiException.badRequest("Parameter 'page' must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("Parameter 'size' must be between 1 and " + MAX_PAGE_SIZE);
        }
        if (sortBy == null || !allowedSortFields.contains(sortBy)) {
            throw ApiException.badRequest("Unsupported sort field. Allowed: " + String.join(", ", allowedSortFields));
        }
        Sort.Direction dir;
        if (direction == null || direction.isBlank() || "desc".equalsIgnoreCase(direction)) {
            dir = Sort.Direction.DESC;
        } else if ("asc".equalsIgnoreCase(direction)) {
            dir = Sort.Direction.ASC;
        } else {
            throw ApiException.badRequest("Parameter 'direction' must be 'asc' or 'desc'");
        }
        return PageRequest.of(page, size, Sort.by(dir, sortBy));
    }

    public static PageRequest of(int page, int size, Sort sort) {
        if (page < 0) {
            throw ApiException.badRequest("Parameter 'page' must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("Parameter 'size' must be between 1 and " + MAX_PAGE_SIZE);
        }
        return PageRequest.of(page, size, sort);
    }
}
