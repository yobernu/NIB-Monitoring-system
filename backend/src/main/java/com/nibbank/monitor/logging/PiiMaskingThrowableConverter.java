package com.nibbank.monitor.logging;

import ch.qos.logback.classic.pattern.ExtendedThrowableProxyConverter;
import ch.qos.logback.classic.spi.IThrowableProxy;
import com.nibbank.monitor.util.PiiMasker;

/** Logback {@code %maskedEx}: stack traces with exception messages PII-masked (e.g. a rejected log line). */
public class PiiMaskingThrowableConverter extends ExtendedThrowableProxyConverter {

    @Override
    protected String throwableProxyToString(IThrowableProxy tp) {
        return PiiMasker.maskText(super.throwableProxyToString(tp));
    }
}
