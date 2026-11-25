package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.service.ResponseCodeDictionary.Outcome;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Status of a correlated transaction, decided only from the evidence stored on the trace and its hops, so the
 * result does not depend on the order in which files or lines arrive:
 * <ol>
 *   <li>an explicit failure code anywhere (ISO 8583 decline, ISO 20022 RJCT / reason code) → FAILED;</li>
 *   <li>an explicit success code anywhere (00, ACSC, ACCC…) → SUCCESS — so a channel that logs a successful
 *       payment at ERROR level is classified by its code, not by its level;</li>
 *   <li>any hop that logged ERROR / CRITICAL → FAILED (an error is never hidden by a later plain INFO entry —
 *       only an explicit success code overrides it);</li>
 *   <li>a terminal hop (core / switch, from the node profile) → SUCCESS, or still IN_PROGRESS while its code is a
 *       pending one;</li>
 *   <li>otherwise IN_PROGRESS (turned into TIMED_OUT by {@link TraceTimeoutService} when nothing more arrives).</li>
 * </ol>
 */
public final class TraceStatusEvaluator {

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";
    public static final String PENDING = "PENDING";
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String TIMED_OUT = "TIMED_OUT";

    private TraceStatusEvaluator() {
    }

    /** Keeps the code that decides the outcome: a failure code wins, then a success code, then the first one seen. */
    public static String decisiveCode(String current, String incoming) {
        if (incoming == null || incoming.isBlank()) {
            return current;
        }
        String in = incoming.trim();
        if (current == null) {
            return in;
        }
        Outcome cur = ResponseCodeDictionary.outcomeOf(current);
        Outcome inc = ResponseCodeDictionary.outcomeOf(in);
        if (cur == Outcome.FAILURE) {
            return current;
        }
        if (inc == Outcome.FAILURE) {
            return in;
        }
        if (cur != Outcome.SUCCESS && inc == Outcome.SUCCESS) {
            return in;
        }
        return current;
    }

    /** A hop's status: its code when explicit, else FAILED when it logged ERROR / CRITICAL, else SUCCESS. */
    public static String hopStatus(TransactionHop hop) {
        return switch (ResponseCodeDictionary.outcomeOf(hop.getResponseCode())) {
            case FAILURE -> FAILED;
            case SUCCESS -> SUCCESS;
            case PENDING -> PENDING;
            case UNKNOWN -> hop.getErrorMessage() != null ? FAILED : SUCCESS;
        };
    }

    public static String traceStatus(TransactionTrace trace, Predicate<String> isTerminalNode) {
        if (codes(trace).anyMatch(c -> ResponseCodeDictionary.outcomeOf(c) == Outcome.FAILURE)) {
            return FAILED;
        }
        if (codes(trace).anyMatch(c -> ResponseCodeDictionary.outcomeOf(c) == Outcome.SUCCESS)) {
            return SUCCESS;
        }
        if (trace.getHops().stream().anyMatch(h -> FAILED.equals(hopStatus(h)))) {
            return FAILED;
        }
        List<String> terminal = trace.getHops().stream()
            .filter(h -> h.getServerName() != null && isTerminalNode.test(h.getServerName()))
            .map(TraceStatusEvaluator::hopStatus)
            .toList();
        if (!terminal.isEmpty()) {
            return terminal.contains(PENDING) ? IN_PROGRESS : SUCCESS;
        }
        return IN_PROGRESS;
    }

    /** Why a FAILED trace failed: the reject reason, else the first failing hop's error, else the code's meaning. */
    public static String failureReason(TransactionTrace trace) {
        if (trace.getRejectReason() != null) {
            return trace.getRejectReason();
        }
        String hopError = trace.getHops().stream()
            .filter(h -> FAILED.equals(hopStatus(h)) && h.getErrorMessage() != null)
            .min(Comparator.comparing(TransactionHop::getRequestTimestamp, Comparator.nullsLast(Comparator.naturalOrder())))
            .map(TransactionHop::getErrorMessage)
            .orElse(null);
        if (hopError != null) {
            return hopError;
        }
        return codes(trace)
            .filter(c -> ResponseCodeDictionary.outcomeOf(c) == Outcome.FAILURE)
            .findFirst()
            .map(c -> "Response code " + c + ResponseCodeDictionary.lookup(c).map(i -> ": " + i.meaning()).orElse(""))
            .orElse(null);
    }

    private static Stream<String> codes(TransactionTrace trace) {
        return Stream.concat(Stream.of(trace.getExecutionStatus(), trace.getResponseCode()),
                trace.getHops().stream().map(TransactionHop::getResponseCode))
            .filter(Objects::nonNull);
    }
}
