package com.nibbank.monitor.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;

@Service
public class SampleLogGeneratorService {

    private static final Logger log = LoggerFactory.getLogger(SampleLogGeneratorService.class);

    @Value("${nib.log.ingestion.directory:./data/logs}")
    private String baseLogDir;

    public void generateSampleLogFiles() {
        try {
            File baseDir = new File(baseLogDir);
            baseDir.mkdirs();

            generateSuperAppLogs(new File(baseDir, "nib-superapp-srv01"));
            generateWso2Logs(new File(baseDir, "nib-wso2-esb01"));
            generateEthSwitchLogs(new File(baseDir, "nib-ethswitch-gw01"));
            generateT24Logs(new File(baseDir, "nib-t24-core01"));

            log.info("Realistic sample log files generated successfully in: {}", baseDir.getAbsolutePath());
        } catch (Exception e) {
            log.error("Failed to generate sample logs", e);
        }
    }

    private void generateSuperAppLogs(File dir) throws Exception {
        dir.mkdirs();
        File file = new File(dir, "superapp_api.log");
        try (PrintWriter pw = new PrintWriter(new FileWriter(file, false))) {
            // Infrastructure logs
            pw.println("2026-10-01 10:00:00.100 | INFO | nib-superapp-srv01 | HealthCheckService | System heartbeat OK - Memory: 42% utilized | Status: 200");
            pw.println("2026-10-01 10:05:00.200 | WARN | nib-superapp-srv01 | RateLimiter | Rate limit threshold reached for subnet 196.188.12.0/24");

            // Multi-Hop Journey 1: TX-NIB-10001 (Success P2P Transfer ETB 2500)
            pw.println("2026-10-01 10:15:30.100 | INFO | nib-superapp-srv01 | TransferService | TX-NIB-10001 | +251911223344 | 700012345678 | 2500.00 | Customer initiated interbank transfer to 700098765432");

            // Multi-Hop Journey 2: TX-NIB-10002 (Success Airtime Topup ETB 100)
            pw.println("2026-10-01 10:16:10.150 | INFO | nib-superapp-srv01 | TopupService | TX-NIB-10002 | +251922334455 | 700045678901 | 100.00 | EthioTelecom airtime topup request");

            // Multi-Hop Journey 3: TX-NIB-10003 (Insufficient Balance Failure ETB 50,000)
            pw.println("2026-10-01 10:17:00.050 | INFO | nib-superapp-srv01 | TransferService | TX-NIB-10003 | +251933445566 | 700055443322 | 50000.00 | Customer initiated high-value merchant payment");

            // Multi-Hop Journey 4: TX-NIB-10004 (EthSwitch Gateway Timeout ETB 15,000)
            pw.println("2026-10-01 10:18:20.100 | INFO | nib-superapp-srv01 | InstantPaymentService | TX-NIB-10004 | +251944556677 | 700077889900 | 15000.00 | Customer initiated EthSwitch instant transfer");
            pw.println("2026-10-01 10:18:25.500 | ERROR | nib-superapp-srv01 | InstantPaymentService | TX-NIB-10004 | +251944556677 | 700077889900 | 15000.00 | Downstream gateway timeout reported by WSO2 ESB | DownstreamGatewayTimeoutException: WSO2 ESB timed out after 5000ms");
        }
    }

    private void generateWso2Logs(File dir) throws Exception {
        dir.mkdirs();
        File file = new File(dir, "wso2carbon.log");
        try (PrintWriter pw = new PrintWriter(new FileWriter(file, false))) {
            // Infrastructure log
            pw.println("[2026-10-01 10:01:00.000] [WARN] [nib-wso2-esb01] [SynapseArtifactDeploymentStore] Thread pool worker queue reached 75% capacity");

            // Journey 1 Hop 2 (WSO2 mediating TX-NIB-10001)
            pw.println("[2026-10-01 10:15:30.250] [INFO] [nib-wso2-esb01] [MediatorService] <TransactionId>TX-NIB-10001</TransactionId><PhoneNumber>+251911223344</PhoneNumber><SenderAccount>700012345678</SenderAccount><Amount>2500.00</Amount><Currency>ETB</Currency><Message>Mediating interbank transfer to EthSwitch IPS</Message>");

            // Journey 2 Hop 2 (WSO2 mediating TX-NIB-10002)
            pw.println("[2026-10-01 10:16:10.220] [INFO] [nib-wso2-esb01] [TopupMediator] <TransactionId>TX-NIB-10002</TransactionId><PhoneNumber>+251922334455</PhoneNumber><SenderAccount>700045678901</SenderAccount><Amount>100.00</Amount><Currency>ETB</Currency><Message>Airtime topup routed to T24 Core</Message>");

            // Journey 3 Hop 2 (WSO2 mediating TX-NIB-10003)
            pw.println("[2026-10-01 10:17:00.120] [INFO] [nib-wso2-esb01] [MediatorService] <TransactionId>TX-NIB-10003</TransactionId><PhoneNumber>+251933445566</PhoneNumber><SenderAccount>700055443322</SenderAccount><Amount>50000.00</Amount><Currency>ETB</Currency><Message>Merchant payment routed to T24 Core for debit</Message>");
            pw.println("[2026-10-01 10:17:00.600] [ERROR] [nib-wso2-esb01] [MediatorService] <TransactionId>TX-NIB-10003</TransactionId><PhoneNumber>+251933445566</PhoneNumber><SenderAccount>700055443322</SenderAccount><Amount>50000.00</Amount><ResponseCode>51</ResponseCode><Message>T24 Core returned debit failure: Insufficient Funds</Message><Exception>com.temenos.t24.exception.PostingException: Insufficient available funds</Exception>");

            // Journey 4 Hop 2 (WSO2 mediating TX-NIB-10004)
            pw.println("[2026-10-01 10:18:20.250] [INFO] [nib-wso2-esb01] [EthSwitchProxy] <TransactionId>TX-NIB-10004</TransactionId><PhoneNumber>+251944556677</PhoneNumber><SenderAccount>700077889900</SenderAccount><Amount>15000.00</Amount><Message>Forwarding payment to EthSwitch Gateway node 10.10.40.12</Message>");
            pw.println("[2026-10-01 10:18:25.400] [CRITICAL] [nib-wso2-esb01] [EthSwitchProxy] <TransactionId>TX-NIB-10004</TransactionId><ResponseCode>96</ResponseCode><Message>EthSwitch Gateway timed out after 5000ms</Message><Exception>java.net.SocketTimeoutException: Read timed out connecting to 10.10.40.12:8443</Exception>");
        }
    }

    private void generateEthSwitchLogs(File dir) throws Exception {
        dir.mkdirs();
        File file = new File(dir, "ethswitch_ips.log");
        try (PrintWriter pw = new PrintWriter(new FileWriter(file, false))) {
            // Infrastructure log
            pw.println("[2026-10-01 10:03:00.000] [INFO] [nib-ethswitch-gw01] [NetworkHeartbeat] EthSwitch ISO8583 Echo test handshake accepted");

            // Journey 1 Hop 3 (EthSwitch IPS approval TX-NIB-10001)
            pw.println("[2026-10-01 10:15:30.400] [INFO] [nib-ethswitch-gw01] [IpsProtocolHandler] <TransactionId>TX-NIB-10001</TransactionId><SenderAccount>700012345678</SenderAccount><Amount>2500.00</Amount><ResponseCode>00</ResponseCode><Message>EthSwitch IPS interbank transaction authorized by beneficiary bank</Message>");

            // Journey 4 Hop 3 (EthSwitch GW network drop TX-NIB-10004)
            pw.println("[2026-10-01 10:18:24.900] [CRITICAL] [nib-ethswitch-gw01] [IpsProtocolHandler] <TransactionId>TX-NIB-10004</TransactionId><ResponseCode>96</ResponseCode><Message>National Switch link dropped during in-flight transaction</Message><Exception>org.apache.axis2.AxisFault: The system cannot infer the transport information from the URL</Exception>");
        }
    }

    private void generateT24Logs(File dir) throws Exception {
        dir.mkdirs();
        File file = new File(dir, "t24_trans.log");
        try (PrintWriter pw = new PrintWriter(new FileWriter(file, false))) {
            // Infrastructure log
            pw.println("2026-10-01 10:02:00.000 [INFO] nib-t24-core01 HikariCP: Database connection pool healthy: 48 active, 12 idle");

            // Journey 1 Hop 4 (T24 Core final settlement TX-NIB-10001)
            pw.println("2026-10-01 10:15:30.550 [INFO] nib-t24-core01 T24PostingService: TX-NIB-10001 Account 700012345678 debited 2500.00 ETB ledger updated successfully");

            // Journey 2 Hop 3 (T24 Core settlement TX-NIB-10002)
            pw.println("2026-10-01 10:16:10.350 [INFO] nib-t24-core01 T24AirtimeService: TX-NIB-10002 Account 700045678901 debited 100.00 ETB for Airtime topup");

            // Journey 3 Hop 3 (T24 Core Failure TX-NIB-10003)
            pw.println("2026-10-01 10:17:00.450 [ERROR] nib-t24-core01 T24PostingService: TX-NIB-10003 Account 700055443322 debit 50000.00 ETB rejected: Insufficient available balance (Available: 1240.50 ETB)");
        }
    }
}

