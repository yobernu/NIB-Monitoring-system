package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.LogLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** FR-1.3 — WSO2 ESB / EthSwitch IPS bracketed + XML strategy. */
class XmlBracketedParserTest {

    private final XmlBracketedParser parser = new XmlBracketedParser();

    @Test
    @DisplayName("[TS] [LEVEL] [SERVER] [SERVICE] + XML tags")
    void parsesBracketedXmlLine() {
        String line = "[2026-10-01 10:15:30.250] [INFO] [nib-wso2-esb01] [MediatorService] "
            + "<TransactionId>TX-NIB-10001</TransactionId><PhoneNumber>+251911223344</PhoneNumber>"
            + "<SenderAccount>700012345678</SenderAccount><Amount>2500.00</Amount><Currency>ETB</Currency>"
            + "<Message>Mediating interbank transfer to EthSwitch IPS</Message>";

        ParsedLogResult r = parser.parse(line, "fallback");

        assertEquals(LocalDateTime.of(2026, 10, 1, 10, 15, 30, 250_000_000), r.getTimestamp());
        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("nib-wso2-esb01", r.getServerName());
        assertEquals("MediatorService", r.getServiceName());
        assertEquals("TX-NIB-10001", r.getTransactionId());
        assertEquals("+251911223344", r.getPhoneNumber());
        assertEquals("700012345678", r.getAccountNumber());
        assertEquals(0, new BigDecimal("2500.00").compareTo(r.getAmount()));
        assertEquals("ETB", r.getCurrency());
        assertEquals("Mediating interbank transfer to EthSwitch IPS", r.getMessage());
        assertEquals("WSO2_ESB", r.getChannel());
    }

    @Test
    @DisplayName("Error line captures exception and response code")
    void parsesErrorWithExceptionAndResponseCode() {
        String line = "[2026-10-01 10:17:00.600] [ERROR] [nib-wso2-esb01] [MediatorService] "
            + "<TransactionId>TX-NIB-10003</TransactionId><ResponseCode>51</ResponseCode>"
            + "<Message>T24 Core returned debit failure: Insufficient Funds</Message>"
            + "<Exception>com.temenos.t24.exception.PostingException: Insufficient available funds</Exception>";

        ParsedLogResult r = parser.parse(line, null);

        assertEquals(LogLevel.ERROR, r.getLogLevel());
        assertEquals("51", r.getResponseCode());
        assertEquals("com.temenos.t24.exception.PostingException: Insufficient available funds", r.getExceptionDetails());
    }

    @Test
    @DisplayName("EthSwitch server gets the ETHSWITCH channel")
    void ethswitchChannel() {
        String line = "[2026-10-01 10:18:21.000] [INFO] [nib-ethswitch-gw01] [IpsGateway] <TransactionId>TX-9</TransactionId>";
        assertEquals("ETHSWITCH", parser.parse(line, null).getChannel());
    }

    @Test
    @DisplayName("HTML-escaped ISO 20022 pacs.002 envelope is decoded and mapped")
    void parsesEscapedIso20022Envelope() {
        String body = "<FPEnvelope><document:Document>"
            + "<OrgnlMsgId>IPS-MSG-001</OrgnlMsgId><OrgnlTxId>FT26209L6VB6</OrgnlTxId><TxSts>ACSC</TxSts>"
            + "<IntrBkSttlmAmt Ccy=\"ETB\">1500.75</IntrBkSttlmAmt>"
            + "<Dbtr><Nm>Abebe Kebede</Nm></Dbtr><DbtrAcct><Id><Othr><Id>700084380207</Id></Othr></Id></DbtrAcct>"
            + "<Cdtr><Nm>Almaz Tesfaye</Nm></Cdtr><CdtrAcct><Id><Othr><Id>1000123456789</Id></Othr></Id></CdtrAcct>"
            + "<InstgAgt><FinInstnId><Othr><Id>CBETETAA</Id></Othr></FinInstnId></InstgAgt>"
            + "<InstdAgt><FinInstnId><Othr><Id>NIBIETAA</Id></Othr></FinInstnId></InstdAgt>"
            + "<Ustrd>School fees</Ustrd>"
            + "</document:Document></FPEnvelope>";
        String escaped = body.replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
        String line = "[2026-10-01 11:00:00,123] [INFO] [nib-ethswitch-gw01] [IpsInbound] " + escaped;

        ParsedLogResult r = parser.parse(line, null);

        assertEquals(LocalDateTime.of(2026, 10, 1, 11, 0, 0, 123_000_000), r.getTimestamp(), "comma millis must be accepted");
        assertEquals("FT26209L6VB6", r.getTransactionId());
        assertEquals("IPS-MSG-001", r.getIpsMessageId());
        assertEquals("ACSC", r.getExecutionStatus());
        assertEquals(0, new BigDecimal("1500.75").compareTo(r.getAmount()));
        assertEquals("ETB", r.getCurrency());
        assertEquals("700084380207", r.getAccountNumber());
        assertEquals("1000123456789", r.getCreditorAccount());
        assertEquals("Abebe Kebede", r.getDebtorName());
        assertEquals("Almaz Tesfaye", r.getCreditorName());
        assertEquals("CBETETAA", r.getSenderBank());
        assertEquals("NIBIETAA", r.getReceiverBank());
        assertEquals("School fees", r.getRemarks());
        assertNotNull(r.getMessage());
        assertTrue(r.getMessage().contains("FT26209L6VB6"));
    }

    @Test
    @DisplayName("WSO2 Carbon prefix with JSON payload")
    void parsesWso2CarbonJsonPayload() {
        String line = "[2026-07-27 21:20:07,817]  INFO {API_LOGGER} - Payload: {\"transactionId\":\"TX-JSON-1\",\"phoneNumber\":\"+251900000001\",\"amount\": 99.5,\"accountNumber\":\"700011112222\",\"status\":\"SUCCESS\"}";

        ParsedLogResult r = parser.parse(line, null);

        assertEquals(LogLevel.INFO, r.getLogLevel());
        assertEquals("nib-wso2-esb01", r.getServerName(), "default server when carbon prefix has no server");
        assertEquals("API_LOGGER", r.getServiceName());
        assertEquals("TX-JSON-1", r.getTransactionId());
        assertEquals("+251900000001", r.getPhoneNumber());
        assertEquals("700011112222", r.getAccountNumber());
        assertEquals(0, new BigDecimal("99.5").compareTo(r.getAmount()));
        assertEquals("SUCCESS", r.getExecutionStatus());
    }

    @Test
    @DisplayName("Infra bracketed line without XML still produces a readable message")
    void infraLineWithoutXml() {
        String line = "[2026-10-01 10:01:00.000] [WARN] [nib-wso2-esb01] [SynapseArtifactDeploymentStore] Thread pool worker queue reached 75% capacity";
        ParsedLogResult r = parser.parse(line, null);
        assertEquals(LogLevel.WARN, r.getLogLevel());
        assertNull(r.getTransactionId());
        assertEquals("Thread pool worker queue reached 75% capacity", r.getMessage());
    }

    @Test
    @DisplayName("Very long free text is truncated to ~250 chars in message")
    void longFreeTextTruncated() {
        String line = "[2026-10-01 10:01:00.000] [INFO] [nib-wso2-esb01] [Svc] " + "y".repeat(1000);
        assertTrue(parser.parse(line, null).getMessage().length() <= 253);
    }

    @Test
    void supportsDetection() {
        assertTrue(parser.supports("[2026] [INFO] [a] [b] x", null));
        assertTrue(parser.supports("anything", "XML_BRACKETED"));
        assertTrue(parser.supports("text <TransactionId>1</TransactionId>", null));
        assertFalse(parser.supports("plain text line", "STANDARD"));
        assertFalse(parser.supports(null, null));
        assertFalse(parser.supports("  ", "XML_BRACKETED"));
        assertFalse(parser.supports("[x] at System.Net.Http.HttpClient.Send()", "XML_BRACKETED"), "noise must be refused");
    }

    @Test
    @DisplayName("Malformed / unclosed XML does not throw")
    void malformedXmlDoesNotThrow() {
        assertDoesNotThrow(() -> parser.parse("[2026-10-01 10:00:00] [INFO] [nib-wso2-esb01] [Svc] <TransactionId>TX-1<Amount>abc</Amount", null));
        assertDoesNotThrow(() -> parser.parse("[[[[]]]] <<<>>> </ </", null));
    }
}
