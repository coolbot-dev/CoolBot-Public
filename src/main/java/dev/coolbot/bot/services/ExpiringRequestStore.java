package dev.coolbot.bot.services;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public class ExpiringRequestStore<T> {

    private final long ttlMs;
    private final Supplier<String> idSupplier;
    private final LongSupplier nowSupplier;
    private final ConcurrentHashMap<String, StoreEntry<T>> store = new ConcurrentHashMap<>();

    public ExpiringRequestStore(long ttlMs) {
        this(ttlMs, () -> UUID.randomUUID().toString(), System::currentTimeMillis);
    }

    public ExpiringRequestStore(long ttlMs, Supplier<String> idSupplier, LongSupplier nowSupplier) {
        this.ttlMs = ttlMs;
        this.idSupplier = idSupplier;
        this.nowSupplier = nowSupplier;
    }

    public String put(Function<String, T> valueFactory) {
        String requestId = idSupplier.get();
        long expiresAt = nowSupplier.getAsLong() + ttlMs;
        store.put(requestId, new StoreEntry<>(valueFactory.apply(requestId), expiresAt));
        return requestId;
    }

    public T get(String requestId) {
        StoreEntry<T> entry = store.get(requestId);
        if (entry == null) {
            return null;
        }
        if (nowSupplier.getAsLong() > entry.expiresAt()) {
            store.remove(requestId);
            return null;
        }
        return entry.value();
    }

    public T remove(String requestId) {
        StoreEntry<T> entry = store.remove(requestId);
        return entry != null ? entry.value() : null;
    }

    private record StoreEntry<T>(T value, long expiresAt) {}
}
