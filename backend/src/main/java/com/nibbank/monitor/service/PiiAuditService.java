package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.PiiAuditLog;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.PiiAuditLogRepository;
import com.nibbank.monitor.util.LogSanitizer;
import com.nibbank.monitor.util.PiiMasker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Audited PII unmasking (FR-4.2 – FR-4.4).
 * Every successful unmask writes an append-only {@link PiiAuditLog} row in the same transaction as the
 * read; if the audit write fails, no plaintext is returned.
 */
@Service
public class PiiAuditService {

    private static final Logger log = LoggerFactory.getLogger(PiiAuditService.class);
    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");

    public static final int MIN_JUSTIFICATION = 10;
    public static final int MAX_JUSTIFICATION = 500;

    private final PiiAuditLogRepository piiAuditLogRepository;
    private final LogEntryRepository logEntryRepository;

    public PiiAuditService(PiiAuditLogRepository piiAuditLogRepository,
                           LogEntryRepository logEntryRepository) {
        this.piiAuditLogRepository = piiAuditLogRepository;
        this.logEntryRepository = logEntryRepository;
    }

    /** @deprecated use {@link PiiMasker#maskPhone(String)} */
    @Deprecated
    public static String maskPhone(String phone) {
        return PiiMasker.maskPhone(phone);
    }

    /** @deprecated use {@link PiiMasker#maskAccount(String)} */
    @Deprecated
    public static String maskAccount(String account) {
        return PiiMasker.maskAccount(account);
    }

    public static String normalizeJustification(String justification) {
        String j = justification == null ? "" : justification.trim();
        if (j.length() < MIN_JUSTIFICATION || j.length() > MAX_JUSTIFICATION) {
            throw ApiException.badRequest("A business justification of " + MIN_JUSTIFICATION + " to "
                + MAX_JUSTIFICATION + " characters is required (e.g. dispute ticket number and reason)");
        }
        return j;
    }

    @Transactional
    public PiiAuditLog recordAccess(String operatorUsername, String action, Long recordId,
                                    String resourceType, String maskedData, String justification, String clientIp) {
        if (operatorUsername == null || operatorUsername.isBlank()) {
            throw new IllegalStateException("PII access must be attributed to an authenticated operator");
        }
        PiiAuditLog audit = new PiiAuditLog(
            operatorUsername,
            action,
            recordId,
            resourceType,
            maskedData != null ? maskedData : "N/A",
            normalizeJustification(justification),
            clientIp != null ? clientIp : "unknown"
        );
        PiiAuditLog saved = piiAuditLogRepository.save(audit);
        securityAudit.info("PII_ACCESS user={} action={} record={} ip={}",
            LogSanitizer.clean(operatorUsername), action, recordId, LogSanitizer.clean(clientIp));
        return saved;
    }

    @Transactional
    public Map<String, String> unmaskLogPii(Long logId, String operatorUsername, String justification, String clientIp) {
        String reason = normalizeJustification(justification);
        LogEntry entry = logEntryRepository.findById(logId)
            .orElseThrow(() -> ApiException.notFound("Log entry not found"));

        String phone = blankToNull(entry.getPhoneNumber());
        String account = blankToNull(entry.getAccountNumber());
        String creditorAccount = blankToNull(entry.getCreditorAccount());
        String debtorName = blankToNull(entry.getDebtorName());
        String creditorName = blankToNull(entry.getCreditorName());

        if (phone == null && account == null && creditorAccount == null && debtorName == null && creditorName == null) {
            throw ApiException.unprocessable("This log entry contains no customer PII to unmask");
        }

        List<String> summary = new ArrayList<>();
        if (phone != null) summary.add("Phone: " + PiiMasker.maskPhone(phone));
        if (account != null) summary.add("Account: " + PiiMasker.maskAccount(account));
        if (creditorAccount != null) summary.add("Creditor account: " + PiiMasker.maskAccount(creditorAccount));
        if (debtorName != null) summary.add("Debtor: " + PiiMasker.maskName(debtorName));
        if (creditorName != null) summary.add("Creditor: " + PiiMasker.maskName(creditorName));

        PiiAuditLog auditLog = recordAccess(operatorUsername, "UNMASK_CUSTOMER_PII", logId, "LOG_ENTRY",
            String.join(", ", summary), reason, clientIp);

        Map<String, String> response = new HashMap<>();
        response.put("phoneNumber", phone);
        response.put("unmaskedPhoneNumber", phone);
        response.put("accountNumber", account);
        response.put("unmaskedAccountNumber", account);
        response.put("creditorAccount", creditorAccount);
        response.put("debtorName", debtorName);
        response.put("creditorName", creditorName);
        response.put("transactionId", entry.getTransactionId());
        response.put("auditId", String.valueOf(auditLog.getId()));
        log.debug("PII unmasked for log {} (audit {})", logId, auditLog.getId());
        return response;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
