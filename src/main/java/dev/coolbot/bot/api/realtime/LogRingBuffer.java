package dev.coolbot.bot.api.realtime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe ring buffer of the last N log entries for dashboard live-log tail.
 * Capacity is fixed at TAIL_CAPACITY (1000). Oldest entries are overwritten when full.
 * New entries stream to the client via log.entry; the client keeps up to 10k lines.
 */
public final class LogRingBuffer {

    public static final int TAIL_CAPACITY = 1000;

    private static final LogRingBuffer INSTANCE = new LogRingBuffer();

    private final ReentrantLock lock = new ReentrantLock();
    private final LogEntry[] buffer = new LogEntry[TAIL_CAPACITY];
    /** Next write index (0..TAIL_CAPACITY-1). Also indicates how many entries have been written total. */
    private int writeIndex;
    /** Number of entries currently in buffer (capped at TAIL_CAPACITY). */
    private int size;

    public static LogRingBuffer getInstance() {
        return INSTANCE;
    }

    private LogRingBuffer() {}

    /**
     * Append one log entry. Overwrites oldest when full.
     */
    public void append(String level, String message, long ts, String thread) {
        LogEntry entry = new LogEntry(level, message, ts, thread);
        lock.lock();
        try {
            buffer[writeIndex % TAIL_CAPACITY] = entry;
            writeIndex++;
            if (size < TAIL_CAPACITY) {
                size++;
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Return entries with {@code ts >= sinceMs} in chronological order (oldest first).
     */
    public List<LogEntry> getSince(long sinceMs) {
        lock.lock();
        try {
            if (size == 0) {
                return Collections.emptyList();
            }
            int start = size < TAIL_CAPACITY ? 0 : (writeIndex % TAIL_CAPACITY);
            List<LogEntry> result = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                int idx = (start + i) % TAIL_CAPACITY;
                LogEntry entry = buffer[idx];
                if (entry != null && entry.ts >= sinceMs) {
                    result.add(entry);
                }
            }
            return result;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Return up to maxLines entries in chronological order (oldest first).
     * If buffer has fewer than maxLines, returns all.
     */
    public List<LogEntry> getTail(int maxLines) {
        lock.lock();
        try {
            int n = Math.min(size, Math.min(maxLines, TAIL_CAPACITY));
            if (n == 0) {
                return Collections.emptyList();
            }
            int start = size < TAIL_CAPACITY ? 0 : (writeIndex % TAIL_CAPACITY);
            List<LogEntry> result = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                int idx = (start + i) % TAIL_CAPACITY;
                result.add(buffer[idx]);
            }
            return result;
        } finally {
            lock.unlock();
        }
    }

    public static final class LogEntry {
        public final String level;
        public final String message;
        public final long ts;
        public final String thread;

        public LogEntry(String level, String message, long ts, String thread) {
            this.level = level != null ? level : "";
            this.message = message != null ? message : "";
            this.ts = ts;
            this.thread = thread != null ? thread : "";
        }
    }
}
