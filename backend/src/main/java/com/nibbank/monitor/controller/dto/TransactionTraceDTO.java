package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.util.PiiMasker;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * API view of a correlated transaction. Customer PII (accounts, phone, names) and free text
 * (remarks, failure reasons, hop errors) are always masked — plaintext is available only through the
 * audited unmask workflow.
 */
public record TransactionTraceDTO(
    Long id,
    String transactionId,
    String channel,
    String status,
    BigDecimal amount,
    String currency,
    String sourceAccount,
    String destinationAccount,
    String phoneNumber,
    String debtorName,
    String creditorName,
    String senderBank,
    String receiverBank,
    String ipsMessageId,
    String executionStatus,
    /** Decisive response / status code (a failure code wins over a success code). */
    String responseCode,
    /** ISO 20022 reject reason (masked). */
    String rejectReason,
    String remarks,
    LocalDateTime startTime,
    LocalDateTime endTime,
    Long totalLatencyMs,
    Integer hopCount,
    String failureReason,
    LocalDateTime createdAt,
    List<HopDTO> hops) {

    public record HopDTO(
        Long id,
        Integer hopOrder,
        String serverName,
        String serviceName,
        String status,
        LocalDateTime requestTimestamp,
        LocalDateTime responseTimestamp,
        Long latencyMs,
        Long logEntryId,
        String responseCode,
        String errorMessage) {

        static HopDTO from(TransactionHop h) {
            return new HopDTO(h.getId(), h.getHopOrder(), h.getServerName(), h.getServiceName(), h.getStatus(),
                h.getRequestTimestamp(), h.getResponseTimestamp(), h.getLatencyMs(), h.getLogEntryId(),
                h.getResponseCode(), PiiMasker.maskText(h.getErrorMessage()));
        }
    }

    public static TransactionTraceDTO from(TransactionTrace t) {
        if (t == null) {
            return null;
        }
        List<HopDTO> hops = t.getHops() == null ? List.of() : t.getHops().stream()
            .sorted(Comparator.comparing(TransactionHop::getHopOrder, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(TransactionHop::getRequestTimestamp, Comparator.nullsLast(Comparator.naturalOrder())))
            .map(HopDTO::from)
            .toList();
        return new TransactionTraceDTO(
            t.getId(),
            t.getTransactionId(),
            t.getChannel(),
            t.getStatus(),
            t.getAmount(),
            t.getCurrency(),
            PiiMasker.maskAccount(t.getSourceAccount()),
            PiiMasker.maskAccount(t.getDestinationAccount()),
            PiiMasker.maskPhone(t.getPhoneNumber()),
            PiiMasker.maskName(t.getDebtorName()),
            PiiMasker.maskName(t.getCreditorName()),
            t.getSenderBank(),
            t.getReceiverBank(),
            t.getIpsMessageId(),
            t.getExecutionStatus(),
            t.getResponseCode(),
            PiiMasker.maskText(t.getRejectReason()),
            PiiMasker.maskText(t.getRemarks()),
            t.getStartTime(),
            t.getEndTime(),
            t.getTotalLatencyMs(),
            t.getHopCount(),
            PiiMasker.maskText(t.getFailureReason()),
            t.getCreatedAt(),
            hops);
    }
}
