package com.nibbank.monitor.controller.dto;

import java.util.List;

public class IncidentDetailResponse {
    private IncidentDTO incident;
    private AlertDTO relatedAlert;
    private TransactionTraceDTO relatedTransaction;
    private List<LogEntryDTO> relatedLogs;

    public IncidentDetailResponse() {}

    public IncidentDetailResponse(IncidentDTO incident, AlertDTO relatedAlert,
                                  TransactionTraceDTO relatedTransaction, List<LogEntryDTO> relatedLogs) {
        this.incident = incident;
        this.relatedAlert = relatedAlert;
        this.relatedTransaction = relatedTransaction;
        this.relatedLogs = relatedLogs;
    }

    public IncidentDTO getIncident() { return incident; }
    public void setIncident(IncidentDTO incident) { this.incident = incident; }

    public AlertDTO getRelatedAlert() { return relatedAlert; }
    public void setRelatedAlert(AlertDTO relatedAlert) { this.relatedAlert = relatedAlert; }

    public TransactionTraceDTO getRelatedTransaction() { return relatedTransaction; }
    public void setRelatedTransaction(TransactionTraceDTO relatedTransaction) { this.relatedTransaction = relatedTransaction; }

    public List<LogEntryDTO> getRelatedLogs() { return relatedLogs; }
    public void setRelatedLogs(List<LogEntryDTO> relatedLogs) { this.relatedLogs = relatedLogs; }
}
