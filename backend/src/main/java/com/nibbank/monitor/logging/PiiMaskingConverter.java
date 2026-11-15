package com.nibbank.monitor.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.nibbank.monitor.util.PiiMasker;

/**
 * Logback {@code %maskedMsg}: masks customer phone and account numbers in every log message before it
 * reaches a file or the console. Defence in depth: application code already avoids logging PII, but a
 * parser exception or a third-party message must not leak it either.
 */
public class PiiMaskingConverter extends MessageConverter {

    @Override
    public String convert(ILoggingEvent event) {
        return PiiMasker.maskText(super.convert(event));
    }
}
