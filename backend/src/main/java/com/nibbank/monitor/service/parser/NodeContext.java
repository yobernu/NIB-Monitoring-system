package com.nibbank.monitor.service.parser;

import com.nibbank.monitor.entity.ServerNode;

import java.time.ZoneId;
import java.util.Locale;

/**
 * The node a file belongs to, as parsers and ingestion need it. The node is authoritative for attribution:
 * a server name written inside a line is never used to re-attribute the line.
 *
 * @param zone     zone of time stamps written without an offset (the node's profile, else the application zone)
 * @param appZone  zone stored timestamps are expressed in
 */
public record NodeContext(String name, String ipAddress, String logFormat, ZoneId zone, ZoneId appZone,
                          String channel, String minLevel, Integer pipelineOrder, boolean terminalHop) {

    public static NodeContext of(ServerNode node, ZoneId appZone) {
        ZoneId zone = node.getTimeZone() == null ? appZone : ZoneId.of(node.getTimeZone());
        return new NodeContext(node.getName(), node.getIpAddress(), normaliseFormat(node.getLogFormat()), zone, appZone,
            node.getChannel(), node.getMinLevel(), node.getPipelineOrder(), node.isTerminalHop());
    }

    /** A node that is not registered (single-line callers only): attribution by name, application zone. */
    public static NodeContext unregistered(String name, String logFormat, ZoneId appZone) {
        return new NodeContext(name, null, normaliseFormat(logFormat), appZone, appZone, null, null, null, false);
    }

    /** The same node read with another format (single-line callers that state the format of their line). */
    public NodeContext withFormat(String format) {
        return new NodeContext(name, ipAddress, normaliseFormat(format), zone, appZone, channel, minLevel, pipelineOrder, terminalHop);
    }

    /** STANDARD is the historical name of the T24 structured-text format. */
    public static String normaliseFormat(String format) {
        String f = format == null ? "" : format.trim().toUpperCase(Locale.ROOT);
        return "STANDARD".equals(f) ? "STRUCTURED_TEXT" : f;
    }
}
