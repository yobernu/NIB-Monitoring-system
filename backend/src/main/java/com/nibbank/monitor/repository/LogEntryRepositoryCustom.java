package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.LogEntry;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

public interface LogEntryRepositoryCustom {

    /**
     * A page plus a total that is exact up to {@code countCap} rows. Counting every match of a broad filter
     * over millions of lines would cost more than the page itself; beyond the cap the UI shows "10,000+".
     */
    CappedPage findPageCapped(Specification<LogEntry> spec, Pageable pageable, int countCap);

    record CappedPage(List<LogEntry> content, int page, int size, long totalItems, boolean totalCapped) {
        public int totalPages() {
            return (int) ((totalItems + size - 1) / size);
        }
    }
}
