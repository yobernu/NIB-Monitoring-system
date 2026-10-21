package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.Incident;
import com.nibbank.monitor.entity.TransactionTrace;
import java.util.List;

public class IncidentDetailResponse {
    private Incident incident;
    private AlertEvent relatedAlert;
    private TransactionTrace relatedTransaction;
    private List<LogEntryDTO> relatedLogs;

    public IncidentDetailResponse() {}

    public IncidentDetailResponse(Incident incident, AlertEvent relatedAlert,
                                  TransactionTrace relatedTransaction, List<LogEntryDTO> relatedLogs) {
        this.incident = incident;
        this.relatedAlert = relatedAlert;
        this.relatedTransaction = relatedTransaction;
        this.relatedLogs = relatedLogs;
    }

    public Incident getIncident() { return incident; }
    public void setIncident(Incident incident) { this.incident = incident; }

    public AlertEvent getRelatedAlert() { return relatedAlert; }
    public void setRelatedAlert(AlertEvent relatedAlert) { this.relatedAlert = relatedAlert; }

    public TransactionTrace getRelatedTransaction() { return relatedTransaction; }
    public void setRelatedTransaction(TransactionTrace relatedTransaction) { this.relatedTransaction = relatedTransaction; }

    public List<LogEntryDTO> getRelatedLogs() { return relatedLogs; }
    public void setRelatedLogs(List<LogEntryDTO> relatedLogs) { this.relatedLogs = relatedLogs; }
}
