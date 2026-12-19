package com.syncmate.client.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.syncmate.client.logging.ClientLogBuffer.LogEntry;

import java.time.Instant;

public class UiLogAppender extends AppenderBase<ILoggingEvent> {

    @Override
    protected void append(ILoggingEvent eventObject) {
        if (eventObject == null) {
            return;
        }
        Instant timestamp = Instant.ofEpochMilli(eventObject.getTimeStamp());
        String level = eventObject.getLevel() != null ? eventObject.getLevel().toString() : "INFO";
        String logger = eventObject.getLoggerName() != null ? eventObject.getLoggerName() : "";
        String message = eventObject.getFormattedMessage() != null ? eventObject.getFormattedMessage() : "";

        ClientLogBuffer.getInstance().append(new LogEntry(timestamp, level, logger, message));
    }
}
