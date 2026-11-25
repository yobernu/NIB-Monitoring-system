package com.nibbank.monitor.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@org.hibernate.annotations.DynamicUpdate // ingestion touches a few aggregate columns per chunk
@Table(name = "transaction_traces", indexes = {
    @Index(name = "idx_tx_trace_id", columnList = "transaction_id", unique = true),
    @Index(name = "idx_tx_trace_status_start", columnList = "status, start_time"),
    @Index(name = "idx_tx_trace_start_time", columnList = "start_time")
})
public class TransactionTrace {

    @Id
    @GeneratedValue(strategy = GenerationType.TABLE, generator = "transaction_traces_ids")
    @TableGenerator(name = "transaction_traces_ids", table = IdBlocks.TABLE, pkColumnName = IdBlocks.NAME_COLUMN,
        valueColumnName = IdBlocks.VALUE_COLUMN, pkColumnValue = "transaction_traces", allocationSize = IdBlocks.BLOCK_SIZE)
    private Long id;

    @Column(name = "transaction_id", nullable = false, unique = true, length = 100)
    private String transactionId;

    @Column(length = 50)
    private String channel; // SUPERAPP, USSD, INTERNET_BANKING, ATM

    @Column(name = "source_account", length = 50)
    private String sourceAccount;

    @Column(name = "destination_account", length = 50)
    private String destinationAccount;

    @Column(name = "debtor_name", length = 150)
    private String debtorName;

    @Column(name = "creditor_name", length = 150)
    private String creditorName;

    @Column(name = "sender_bank", length = 50)
    private String senderBank;

    @Column(name = "receiver_bank", length = 50)
    private String receiverBank;

    @Column(name = "ips_message_id", length = 100)
    private String ipsMessageId;

    @Column(name = "execution_status", length = 50)
    private String executionStatus; // e.g. ACSC, RJCT, PDNG

    @Column(length = 255)
    private String remarks;

    @Column(name = "phone_number", length = 30)
    private String phoneNumber;

    @Column(precision = 18, scale = 2)
    private BigDecimal amount;

    /** As written by the source (ISO 4217); never assumed. */
    @Column(length = 10)
    private String currency;

    @Column(nullable = false, length = 30)
    private String status = "IN_PROGRESS"; // SUCCESS, FAILED, IN_PROGRESS, TIMED_OUT

    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;

    @Column(name = "end_time")
    private LocalDateTime endTime;

    @Column(name = "total_latency_ms")
    private Long totalLatencyMs;

    @Column(name = "hop_count")
    private Integer hopCount = 0;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    /** Last explicit response / status code seen for the transaction (ISO 8583, ISO 20022 or channel). */
    @Column(name = "response_code", length = 20)
    private String responseCode;

    /** ISO 20022 reject reason (code and text) when the transaction was rejected. */
    @Column(name = "reject_reason", length = 255)
    private String rejectReason;

    /** When ingestion last changed this trace (arrival time, used by the time-out rule). */
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "trace", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("hopOrder ASC")
    private List<TransactionHop> hops = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public TransactionTrace() {
    }

    public TransactionTrace(String transactionId, String channel, LocalDateTime startTime) {
        this.transactionId = transactionId;
        this.channel = channel;
        this.startTime = startTime;
        this.status = "IN_PROGRESS";
        this.hopCount = 0;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        if (this.startTime == null) {
            this.startTime = LocalDateTime.now();
        }
    }

    public void addHop(TransactionHop hop) {
        hops.add(hop);
        hop.setTrace(this);
        this.hopCount = hops.size();
    }

    // Getters and Setters
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public String getSourceAccount() {
        return sourceAccount;
    }

    public void setSourceAccount(String sourceAccount) {
        this.sourceAccount = sourceAccount;
    }

    public String getDestinationAccount() {
        return destinationAccount;
    }

    public void setDestinationAccount(String destinationAccount) {
        this.destinationAccount = destinationAccount;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getStartTime() {
        return startTime;
    }

    public void setStartTime(LocalDateTime startTime) {
        this.startTime = startTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public void setEndTime(LocalDateTime endTime) {
        this.endTime = endTime;
    }

    public Long getTotalLatencyMs() {
        return totalLatencyMs;
    }

    public void setTotalLatencyMs(Long totalLatencyMs) {
        this.totalLatencyMs = totalLatencyMs;
    }

    public Integer getHopCount() {
        return hopCount;
    }

    public void setHopCount(Integer hopCount) {
        this.hopCount = hopCount;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public List<TransactionHop> getHops() {
        return hops;
    }

    public void setHops(List<TransactionHop> hops) {
        this.hops = hops;
        if (hops != null) {
            this.hopCount = hops.size();
        }
    }

    public String getDebtorName() {
        return debtorName;
    }

    public void setDebtorName(String debtorName) {
        this.debtorName = debtorName;
    }

    public String getCreditorName() {
        return creditorName;
    }

    public void setCreditorName(String creditorName) {
        this.creditorName = creditorName;
    }

    public String getSenderBank() {
        return senderBank;
    }

    public void setSenderBank(String senderBank) {
        this.senderBank = senderBank;
    }

    public String getReceiverBank() {
        return receiverBank;
    }

    public void setReceiverBank(String receiverBank) {
        this.receiverBank = receiverBank;
    }

    public String getIpsMessageId() {
        return ipsMessageId;
    }

    public void setIpsMessageId(String ipsMessageId) {
        this.ipsMessageId = ipsMessageId;
    }

    public String getExecutionStatus() {
        return executionStatus;
    }

    public void setExecutionStatus(String executionStatus) {
        this.executionStatus = executionStatus;
    }

    public String getRemarks() {
        return remarks;
    }

    public void setRemarks(String remarks) {
        this.remarks = remarks;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public String getResponseCode() { return responseCode; }
    public void setResponseCode(String responseCode) { this.responseCode = responseCode; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
