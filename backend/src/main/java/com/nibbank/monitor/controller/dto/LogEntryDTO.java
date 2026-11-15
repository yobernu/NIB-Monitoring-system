package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.util.PiiMasker;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class LogEntryDTO {

    private Long id;
    private LocalDateTime timestamp;
    private LogLevel logLevel;
    private String serverName;
    private String serverIp;
    private String serviceName;
    private String message;
    private String exceptionDetails;
    private String rawLog;
    private String transactionId;
    private String phoneNumber; // Masked
    private String accountNumber; // Masked
    private String creditorAccount; // Masked
    private String debtorName;
    private String creditorName;
    private String senderBank;
    private String receiverBank;
    private String ipsMessageId;
    private String executionStatus;
    private String remarks;
    private BigDecimal amount;
    private String currency;
    private String channel;
    private String responseCode;
    private Integer hopSequence;
    private Boolean isOnline;
    /** FR-3.2: the (unmasked) account is a Nib 7000-series customer account. */
    private boolean customerAccountVerified;

    public static LogEntryDTO fromEntity(LogEntry entity, boolean maskPii) {
        if (entity == null) return null;
        LogEntryDTO dto = new LogEntryDTO();
        dto.setId(entity.getId());
        dto.setTimestamp(entity.getTimestamp());
        dto.setLogLevel(entity.getLogLevel());
        dto.setServerName(entity.getServerName());
        dto.setServerIp(entity.getServerIp());
        dto.setServiceName(entity.getServiceName());
        dto.setTransactionId(entity.getTransactionId());
        dto.setAmount(entity.getAmount());
        dto.setCurrency(entity.getCurrency());
        dto.setChannel(entity.getChannel());
        dto.setResponseCode(entity.getResponseCode());
        dto.setHopSequence(entity.getHopSequence());
        dto.setIsOnline(entity.getIsOnline());
        dto.setSenderBank(entity.getSenderBank());
        dto.setReceiverBank(entity.getReceiverBank());
        dto.setIpsMessageId(entity.getIpsMessageId());
        dto.setExecutionStatus(entity.getExecutionStatus());
        dto.setCustomerAccountVerified(com.nibbank.monitor.util.NibAccounts.isCustomerAccount(entity.getAccountNumber()));

        if (maskPii) {
            // FR-4.1 / NFR-1.4: structured PII and any PII embedded in free text are masked by default
            dto.setMessage(PiiMasker.maskText(entity.getMessage()));
            dto.setExceptionDetails(PiiMasker.maskText(entity.getExceptionDetails()));
            dto.setRawLog(PiiMasker.maskText(entity.getRawLog()));
            dto.setRemarks(PiiMasker.maskText(entity.getRemarks()));
            dto.setDebtorName(PiiMasker.maskName(entity.getDebtorName()));
            dto.setCreditorName(PiiMasker.maskName(entity.getCreditorName()));
            dto.setPhoneNumber(PiiMasker.maskPhone(entity.getPhoneNumber()));
            dto.setAccountNumber(PiiMasker.maskAccount(entity.getAccountNumber()));
            dto.setCreditorAccount(PiiMasker.maskAccount(entity.getCreditorAccount()));
        } else {
            dto.setMessage(entity.getMessage());
            dto.setExceptionDetails(entity.getExceptionDetails());
            dto.setRawLog(entity.getRawLog());
            dto.setRemarks(entity.getRemarks());
            dto.setDebtorName(entity.getDebtorName());
            dto.setCreditorName(entity.getCreditorName());
            dto.setPhoneNumber(entity.getPhoneNumber());
            dto.setAccountNumber(entity.getAccountNumber());
            dto.setCreditorAccount(entity.getCreditorAccount());
        }

        return dto;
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

    public void setIsOnline(Boolean online) {
        isOnline = online;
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

    public String getRemarks() {
        return remarks;
    }

    public void setRemarks(String remarks) {
        this.remarks = remarks;
    }

    public boolean isCustomerAccountVerified() {
        return customerAccountVerified;
    }

    public void setCustomerAccountVerified(boolean customerAccountVerified) {
        this.customerAccountVerified = customerAccountVerified;
    }
}
