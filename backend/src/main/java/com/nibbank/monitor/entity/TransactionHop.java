package com.nibbank.monitor.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "transaction_hops", indexes = {
    @Index(name = "idx_hop_trace_id", columnList = "trace_id"),
    @Index(name = "idx_hop_server", columnList = "server_name")
})
public class TransactionHop {

    /** Size of the {@code error_message} column; longer messages are clipped before they are stored. */
    public static final int ERROR_MESSAGE_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.TABLE, generator = "transaction_hops_ids")
    @TableGenerator(name = "transaction_hops_ids", table = IdBlocks.TABLE, pkColumnName = IdBlocks.NAME_COLUMN,
        valueColumnName = IdBlocks.VALUE_COLUMN, pkColumnValue = "transaction_hops", allocationSize = IdBlocks.BLOCK_SIZE)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trace_id", nullable = false)
    @JsonIgnore
    private TransactionTrace trace;

    @Column(name = "hop_order", nullable = false)
    private Integer hopOrder; // 1 = SuperApp, 2 = WSO2 ESB, 3 = T24 Core

    @Column(name = "server_name", nullable = false, length = 100)
    private String serverName;

    @Column(name = "service_name", nullable = false, length = 100)
    private String serviceName;

    @Column(nullable = false, length = 30)
    private String status = "SUCCESS"; // SUCCESS, FAILED, PENDING

    @Column(name = "request_timestamp", nullable = false)
    private LocalDateTime requestTimestamp;

    @Column(name = "response_timestamp")
    private LocalDateTime responseTimestamp;

    @Column(name = "latency_ms")
    private Long latencyMs;

    @Column(name = "log_entry_id")
    private Long logEntryId;

    @Column(name = "error_message", length = ERROR_MESSAGE_LENGTH)
    private String errorMessage;

    @Column(name = "response_code", length = 20)
    private String responseCode;

    public TransactionHop() {
    }

    public TransactionHop(Integer hopOrder, String serverName, String serviceName,
                          String status, LocalDateTime requestTimestamp) {
        this.hopOrder = hopOrder;
        this.serverName = serverName;
        this.serviceName = serviceName;
        this.status = status;
        this.requestTimestamp = requestTimestamp;
    }

    // Getters and Setters
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public TransactionTrace getTrace() {
        return trace;
    }

    public void setTrace(TransactionTrace trace) {
        this.trace = trace;
    }

    public Integer getHopOrder() {
        return hopOrder;
    }

    public void setHopOrder(Integer hopOrder) {
        this.hopOrder = hopOrder;
    }

    public String getServerName() {
        return serverName;
    }

    public void setServerName(String serverName) {
        this.serverName = serverName;
    }

    public String getServiceName() {
        return serviceName;
    }

    public void setServiceName(String serviceName) {
        this.serviceName = serviceName;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getRequestTimestamp() {
        return requestTimestamp;
    }

    public void setRequestTimestamp(LocalDateTime requestTimestamp) {
        this.requestTimestamp = requestTimestamp;
    }

    public LocalDateTime getResponseTimestamp() {
        return responseTimestamp;
    }

    public void setResponseTimestamp(LocalDateTime responseTimestamp) {
        this.responseTimestamp = responseTimestamp;
    }

    public Long getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(Long latencyMs) {
        this.latencyMs = latencyMs;
    }

    public Long getLogEntryId() {
        return logEntryId;
    }

    public void setLogEntryId(Long logEntryId) {
        this.logEntryId = logEntryId;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public String getResponseCode() { return responseCode; }
    public void setResponseCode(String responseCode) { this.responseCode = responseCode; }
}
