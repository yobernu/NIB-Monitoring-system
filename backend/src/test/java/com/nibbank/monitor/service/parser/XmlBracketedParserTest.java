package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static com.nibbank.monitor.service.parser.ParserFixtures.node;
import static com.nibbank.monitor.service.parser.ParserFixtures.rec;
import static org.junit.jupiter.api.Assertions.*;

/** FR-1.3 — WSO2 ESB / EthSwitch bracketed strategy with ISO 20022 / JSON payloads. */
class XmlBracketedParserTest {

    private final XmlBracketedParser parser = new XmlBracketedParser();
    private final NodeContext esb = node("nib-wso2-esb01", "XML_BRACKETED");

    private ParsedLogResult parsed(String text) {
        ParseOutcome o = parser.parse(rec(text), esb);
        assertTrue(o.isParsed(), () -> "expected parsed, got " + o.skipReason());
        return o.result();
    }

    @Test
    @DisplayName("[TS] [LEVEL] [SERVER] [SERVICE] + flat XML")
    void parsesBracketedXmlLine() {
        ParsedLogResult r = parsed("[2026-10-01 10:15:30.250] [INFO] [nib-wso2-esb01] [MediatorService] "
            + "<TransactionId>TX-NIB-10001</TransactionId><PhoneNumber>+251911223344</PhoneNumber>"
            + "<SenderAccount>700012345678</SenderAccount><Amount>2500.00</Amount><Currency>ETB</Currency>"
            + "<Message>Mediating interbank transfer to EthSwitch IPS</Message>");

        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 15, 30, 250_000_000), r.getTimestamp());
        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("MediatorService", r.getServiceName());
        assertEquals("TX-NIB-10001", r.getTransactionId());
        assertEquals("+251911223344", r.getPhoneNumber());
        assertEquals("700012345678", r.getAccountNumber());
        assertEquals(0, new BigDecimal("2500.00").compareTo(r.getAmount()));
        assertEquals("ETB", r.getCurrency());
        assertEquals("Mediating interbank transfer to EthSwitch IPS", r.getMessage());
        assertNull(r.getChannel(), "channel comes from the node profile");
        assertNull(r.getServerName());
    }

    @Test
    @DisplayName("Error line captures exception and response code")
    void parsesErrorWithExceptionAndResponseCode() {
        ParsedLogResult r = parsed("[2026-10-01 10:17:00.600] [ERROR] [nib-wso2-esb01] [MediatorService] "
            + "<TransactionId>TX-NIB-10003</TransactionId><ResponseCode>51</ResponseCode>"
            + "<Message>T24 Core returned debit failure: Insufficient Funds</Message>"
            + "<Exception>com.temenos.t24.exception.PostingException: Insufficient available funds</Exception>");
        assertEquals(LogLevel.ERROR, r.getLogLevel());
        assertEquals("51", r.getResponseCode());
        assertEquals("com.temenos.t24.exception.PostingException: Insufficient available funds", r.getExceptionDetails());
    }

    @Test
    @DisplayName("HTML-escaped ISO 20022 pacs.002 envelope (comma millis) is decoded and mapped")
    void parsesEscapedIso20022Envelope() {
        String body = "<FPEnvelope><document:Document>"
            + "<OrgnlMsgId>IPS-MSG-001</OrgnlMsgId><OrgnlTxId>FT26209L6VB6</OrgnlTxId><TxSts>ACSC</TxSts>"
            + "<IntrBkSttlmAmt Ccy=\"ETB\">1500.75</IntrBkSttlmAmt>"
            + "<Dbtr><Nm>Test Debtor</Nm></Dbtr><DbtrAcct><Id><Othr><Id>700000000207</Id></Othr></Id></DbtrAcct>"
            + "<Cdtr><Nm>Test Creditor</Nm></Cdtr><CdtrAcct><Id><Othr><Id>1000000000789</Id></Othr></Id></CdtrAcct>"
            + "<InstgAgt><FinInstnId><Othr><Id>TESTETAA</Id></Othr></FinInstnId></InstgAgt>"
            + "<InstdAgt><FinInstnId><Othr><Id>NIBIETAA</Id></Othr></FinInstnId></InstdAgt>"
            + "<Ustrd>School fees</Ustrd></document:Document></FPEnvelope>";
        String escaped = body.replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");

        ParsedLogResult r = parsed("[2026-10-01 11:00:00,123] [INFO] [nib-ethswitch-gw01] [IpsInbound] " + escaped);

        assertEquals(LocalDateTime.of(2026, 10, 1, 11, 0, 0, 123_000_000), r.getTimestamp());
        assertEquals("FT26209L6VB6", r.getTransactionId());
        assertEquals("IPS-MSG-001", r.getIpsMessageId());
        assertEquals("ACSC", r.getExecutionStatus());
        assertEquals(0, new BigDecimal("1500.75").compareTo(r.getAmount()));
        assertEquals("ETB", r.getCurrency());
        assertEquals("700000000207", r.getAccountNumber());
        assertEquals("1000000000789", r.getCreditorAccount());
        assertEquals("Test Debtor", r.getDebtorName());
        assertEquals("Test Creditor", r.getCreditorName());
        assertEquals("TESTETAA", r.getSenderBank());
        assertEquals("NIBIETAA", r.getReceiverBank());
        assertEquals("School fees", r.getRemarks());
        assertTrue(r.getMessage().contains("<OrgnlTxId>FT26209L6VB6</OrgnlTxId>"), "stored message is unescaped");
    }

    @Test
    @DisplayName("WSO2 Carbon layout with a pretty-printed, rejected pacs.002 on continuation lines")
    void carbonMultiLineRejection() {
        String entry = "[2026-10-01 11:05:00,001]  INFO {org.apache.synapse.mediators.builtin.LogMediator} - To: /ips/inbound, Payload:\n"
            + "<FIToFIPmtStsRpt>\n"
            + "  <TxInfAndSts>\n"
            + "    <OrgnlTxId>FT26274QWE12</OrgnlTxId>\n"
            + "    <TxSts>RJCT</TxSts>\n"
            + "    <StsRsnInf><Rsn><Cd>AC04</Cd></Rsn><AddtlInf>Account closed</AddtlInf></StsRsnInf>\n"
            + "  </TxInfAndSts>\n"
            + "</FIToFIPmtStsRpt>";
        ParsedLogResult r = parsed(entry);
        assertEquals("org.apache.synapse.mediators.builtin.LogMediator", r.getServiceName());
        assertEquals("FT26274QWE12", r.getTransactionId());
        assertEquals("RJCT", r.getExecutionStatus());
        assertEquals("AC04: Account closed", r.getReasonText());
        assertTrue(r.getMessage().contains("<TxSts>RJCT</TxSts>"));
    }

    @Test
    @DisplayName("WSO2 Carbon prefix with a JSON payload")
    void parsesWso2CarbonJsonPayload() {
        ParsedLogResult r = parsed("[2026-07-27 21:20:07,817]  INFO {API_LOGGER} - Payload: {\"transactionId\":\"TX-JSON-1\",\"phoneNumber\":\"+251900000001\",\"amount\": 99.5,\"accountNumber\":\"700011112222\",\"status\":\"SUCCESS\"}");
        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("API_LOGGER", r.getServiceName());
        assertEquals("TX-JSON-1", r.getTransactionId());
        assertEquals("+251900000001", r.getPhoneNumber());
        assertEquals("700011112222", r.getAccountNumber());
        assertEquals(0, new BigDecimal("99.5").compareTo(r.getAmount()));
        assertEquals("SUCCESS", r.getExecutionStatus());
    }

    @Test
    @DisplayName("Infra bracketed line without XML keeps its text as the message")
    void infraLineWithoutXml() {
        ParsedLogResult r = parsed("[2026-10-01 10:01:00.000] [WARN] [nib-wso2-esb01] [SynapseArtifactDeploymentStore] Thread pool worker queue reached 75% capacity");
        assertEquals(LogLevel.WARN, r.getLogLevel());
        assertNull(r.getTransactionId());
        assertEquals("Thread pool worker queue reached 75% capacity", r.getMessage());
    }

    @Test
    @DisplayName("Java stack trace on continuation lines goes to exception details")
    void javaStackTrace() {
        ParsedLogResult r = parsed("[2026-10-01 10:01:00,000] ERROR {org.apache.synapse.transport.passthru.TargetHandler} - I/O error\n"
            + "java.io.IOException: Connection reset by peer\n\tat sun.nio.ch.SocketDispatcher.read0(Native Method)\n\t... 12 more");
        assertEquals("I/O error", r.getMessage());
        assertTrue(r.getExceptionDetails().startsWith("java.io.IOException"));
    }

    @Test
    @DisplayName("FR-1.3 / FR-2.2: other shapes and bad time stamps are skipped, never guessed")
    void skipsWhatItCannotRead() {
        assertEquals(ParseOutcome.UNRECOGNISED_FORMAT, parser.parse(rec("plain text line"), esb).skipReason());
        assertEquals(ParseOutcome.UNRECOGNISED_FORMAT, parser.parse(rec("[2026-10-01 10:00:00] [NOPE] [a] [b] x"), esb).skipReason());
        assertEquals(ParseOutcome.UNPARSEABLE_TIMESTAMP, parser.parse(rec("[2026-02-30 10:00:00] [INFO] [a] [b] x"), esb).skipReason());
        assertDoesNotThrow(() -> parser.parse(rec("[2026-10-01 10:00:00] [INFO] [w] [Svc] <TransactionId>TX-1<Amount>abc</Amount"), esb));
        assertDoesNotThrow(() -> parser.parse(rec("[[[[]]]] <<<>>> </ </"), esb));
    }
}
