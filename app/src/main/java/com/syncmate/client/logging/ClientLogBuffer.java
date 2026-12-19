package com.syncmate.client.logging;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class ClientLogBuffer {

    public static final int MAX_ENTRIES = 500;
    private static final ClientLogBuffer INSTANCE = new ClientLogBuffer();

    public record LogEntry(Instant timestamp, String level, String logger, String message) {
    }

    private final List<LogEntry> entries = new ArrayList<>(MAX_ENTRIES);
    private final CopyOnWriteArrayList<Consumer<LogEntry>> listeners = new CopyOnWriteArrayList<>();

    private ClientLogBuffer() {
    }

    public static ClientLogBuffer getInstance() {
        return INSTANCE;
    }

    public void append(LogEntry entry) {
        if (entry == null) {
            return;
        }
        synchronized (entries) {
            if (entries.size() >= MAX_ENTRIES) {
                entries.remove(0);
            }
            entries.add(entry);
        }
        for (Consumer<LogEntry> listener : listeners) {
            listener.accept(entry);
        }
    }

    public List<LogEntry> getEntries() {
        synchronized (entries) {
            return List.copyOf(entries);
        }
    }

    public void clear() {
        synchronized (entries) {
            entries.clear();
        }
    }

    public void addListener(Consumer<LogEntry> listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    public void removeListener(Consumer<LogEntry> listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }
}
