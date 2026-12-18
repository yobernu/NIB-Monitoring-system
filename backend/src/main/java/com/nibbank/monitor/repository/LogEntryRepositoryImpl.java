package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.LogEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.query.QueryUtils;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Spring Data fragment implementation for {@link LogEntryRepositoryCustom}. */
@Transactional(readOnly = true)
public class LogEntryRepositoryImpl implements LogEntryRepositoryCustom {

    /** Upper bound for one /api/logs query (statement timeout); 0 disables. */
    private static final String TIMEOUT_HINT = "jakarta.persistence.query.timeout";

    @PersistenceContext
    private EntityManager em;

    /** Read per query from the settings page (group "Logs & export"). */
    @org.springframework.beans.factory.annotation.Autowired
    private com.nibbank.monitor.service.SettingsService settings;

    private int queryTimeoutMs() {
        return settings == null
            ? 10_000
            : settings.integer(com.nibbank.monitor.settings.SettingKeys.LOGS_QUERY_TIMEOUT_MS);
    }

    @Override
    public CappedPage findPageCapped(Specification<LogEntry> spec, Pageable pageable, int countCap) {
        CriteriaBuilder cb = em.getCriteriaBuilder();

        CriteriaQuery<LogEntry> query = cb.createQuery(LogEntry.class);
        Root<LogEntry> root = query.from(LogEntry.class);
        Predicate where = spec == null ? null : spec.toPredicate(root, query, cb);
        if (where != null) {
            query.where(where);
        }
        query.orderBy(QueryUtils.toOrders(pageable.getSort(), root, cb));
        List<LogEntry> content = em.createQuery(query)
            .setHint(TIMEOUT_HINT, queryTimeoutMs())
            .setFirstResult((int) pageable.getOffset())
            .setMaxResults(pageable.getPageSize())
            .getResultList();

        if (pageable.getOffset() == 0 && content.size() < pageable.getPageSize()) {
            return new CappedPage(content, pageable.getPageNumber(), pageable.getPageSize(), content.size(), false);
        }
        // Count by fetching at most cap + 1 keys: bounded work however broad the filter is
        CriteriaQuery<Long> ids = cb.createQuery(Long.class);
        Root<LogEntry> idRoot = ids.from(LogEntry.class);
        Predicate idWhere = spec == null ? null : spec.toPredicate(idRoot, ids, cb);
        ids.select(idRoot.get("id"));
        if (idWhere != null) {
            ids.where(idWhere);
        }
        int found = em.createQuery(ids).setHint(TIMEOUT_HINT, queryTimeoutMs()).setMaxResults(countCap + 1).getResultList().size();
        boolean capped = found > countCap;
        return new CappedPage(content, pageable.getPageNumber(), pageable.getPageSize(), capped ? countCap : found, capped);
    }
}
