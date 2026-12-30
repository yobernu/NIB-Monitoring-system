package com.nibbank.monitor.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
// Indexes are owned by the Flyway migrations (db/migration); these annotations document them.
// A FULLTEXT index ft_logs_message_service (message, service_name) backs free-text search on MySQL.
@Table(name = "logs", indexes = {
    @Index(name = "idx_log_ts_level_server", columnList = "timestamp, log_level, server_name"),
    @Index(name = "idx_log_server_ts", columnList = "server_name, timestamp"),
    @Index(name = "idx_log_level_ts", columnList = "log_level, timestamp"),
    @Index(name = "idx_log_online_level_ts", columnList = "is_online, log_level, timestamp"),
    @Index(name = "idx_log_tx_id", columnList = "transaction_id"),
    @Index(name = "idx_log_account", columnList = "account_number"),
    @Index(name = "idx_log_phone", columnList = "phone_number")
})
public class LogEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.TABLE, generator = "logs_ids")
    @TableGenerator(name = "logs_ids", table = IdBlocks.TABLE, pkColumnName = IdBlocks.NAME_COLUMN,
        valueColumnName = IdBlocks.VALUE_COLUMN, pkColumnValue = "logs", allocationSize = IdBlocks.BLOCK_SIZE)
    private Long id;

    @Column(nullable = false)
    private LocalDateTime timestamp;

    @Enumerated(EnumType.STRING)
    @Column(name = "log_level", nullable = false, length = 20)
    private LogLevel logLevel;

    // Explicit Server Origin attribution
    @Column(name = "server_name", nullable = false, length = 100)
    private String serverName;

    @Column(name = "server_ip", length = 45)
    private String serverIp;

    @Column(name = "service_name", nullable = false, length = 100)
    private String serviceName;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String message;

    @Column(name = "exception_details", columnDefinition = "TEXT")
    private String exceptionDetails;

    @Column(name = "raw_log", columnDefinition = "TEXT")
    private String rawLog;

    // Transactional Fields (Optional / Nullable for system & infra logs)
    @Column(name = "transaction_id", length = 100)
    private String transactionId;

    @Column(name = "phone_number", length = 30)
    private String phoneNumber;

    @Column(name = "account_number", length = 50)
    private String accountNumber;

    @Column(name = "creditor_account", length = 50)
    private String creditorAccount;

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
    private String executionStatus;

    @Column(length = 255)
    private String remarks;

    /** ISO 20022 reject reason of the entry, handed to transaction correlation (not stored on the log row). */
    @Transient
    private String reasonText;

    @Column(precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(length = 10)
    private String currency = "ETB";

    @Column(length = 50)
    // How the transaction reached the bank (SUPERAPP, USSD, ATM, ETHSWITCH ...), copied onto every entry of the
    // transaction from its first hop by TransactionCorrelationService. Null on lines without a transaction.
    private String channel;

    @Column(name = "response_code", length = 20)
    private String responseCode;

    @Column(name = "hop_sequence")
    private Integer hopSequence;

    // Mode flag: indicates if the log arrived in the live streaming buffer
    @Column(name = "is_online", nullable = false)
    private Boolean isOnline = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public LogEntry() {
    }

    public LogEntry(LocalDateTime timestamp, LogLevel logLevel, String serverName, String serverIp,
                    String serviceName, String message, String rawLog) {
        this.timestamp = timestamp;
        this.logLevel = logLevel;
        this.serverName = serverName;
        this.serverIp = serverIp;
        this.serviceName = serviceName;
        this.message = message;
        this.rawLog = rawLog;
        this.isOnline = true;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        if (this.timestamp == null) {
            this.timestamp = LocalDateTime.now();
        }
        if (this.isOnline == null) {
            this.isOnline = false;
        }
    }

    // Getters and Setters
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }

    public LogLevel getLogLevel() {
        return logLevel;
    }

    public void setLogLevel(LogLevel logLevel) {
        this.logLevel = logLevel;
    }

    public String getServerName() {
        return serverName;
    }

    public void setServerName(String serverName) {
        this.serverName = serverName;
    }

    public String getServerIp() {
        return serverIp;
    }

    public void setServerIp(String serverIp) {
        this.serverIp = serverIp;
    }

    public String getServiceName() {
        return serviceName;
    }

    public void setServiceName(String serviceName) {
        this.serviceName = serviceName;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getExceptionDetails() {
        return exceptionDetails;
    }

    public void setExceptionDetails(String exceptionDetails) {
        this.exceptionDetails = exceptionDetails;
    }

    public String getRawLog() {
        return rawLog;
    }

    public void setRawLog(String rawLog) {
        this.rawLog = rawLog;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public void setAccountNumber(String accountNumber) {
        this.accountNumber = accountNumber;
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

    public String getChannel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
    }

    public String getResponseCode() {
        return responseCode;
    }

    public void setResponseCode(String responseCode) {
        this.responseCode = responseCode;
    }

    public Integer getHopSequence() {
        return hopSequence;
    }

    public void setHopSequence(Integer hopSequence) {
        this.hopSequence = hopSequence;
    }

    public Boolean getIsOnline() {
        return isOnline;
    }

    public void setIsOnline(Boolean isOnline) {
        this.isOnline = isOnline;
    }

    public String getCreditorAccount() {
        return creditorAccount;
    }

    public void setCreditorAccount(String creditorAccount) {
        this.creditorAccount = creditorAccount;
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

    public String getReasonText() {
        return reasonText;
    }

    public void setReasonText(String reasonText) {
        this.reasonText = reasonText;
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
}
