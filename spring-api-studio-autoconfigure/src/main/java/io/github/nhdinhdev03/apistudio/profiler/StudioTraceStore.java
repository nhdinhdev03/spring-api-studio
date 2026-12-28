package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe bounded ring buffer storing recent API trace records in memory.
 */
public class StudioTraceStore {

    private final int maxTraces;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final LinkedHashMap<String, ApiTraceRecord> records = new LinkedHashMap<>(16, 0.75f, false);

    public StudioTraceStore(int maxTraces) {
        this.maxTraces = Math.max(10, maxTraces);
    }

    public void record(ApiTraceRecord trace) {
        if (trace == null || trace.traceId() == null) {
            return;
        }
        String id = trace.traceId();
        lock.writeLock().lock();
        try {
            // Remove first so re-recording an existing trace ID moves it to the newest (tail) slot without duplicates.
            records.remove(id);
            records.put(id, trace);
            while (records.size() > maxTraces) {
                Iterator<Map.Entry<String, ApiTraceRecord>> it = records.entrySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                } else {
                    break;
                }
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    public Optional<ApiTraceRecord> findById(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            return Optional.empty();
        }
        lock.readLock().lock();
        try {
            return Optional.ofNullable(records.get(traceId));
        } finally {
            lock.readLock().unlock();
        }
    }

    public List<ApiTraceRecord> listRecent(int limit) {
        int capped = Math.max(1, Math.min(limit, maxTraces));
        lock.readLock().lock();
        try {
            if (records.isEmpty()) {
                return List.of();
            }
            List<ApiTraceRecord> values = new ArrayList<>(records.values());
            int count = Math.min(capped, values.size());
            List<ApiTraceRecord> result = new ArrayList<>(count);
            for (int i = values.size() - 1; i >= values.size() - count; i--) {
                result.add(values.get(i));
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    public void clear() {
        lock.writeLock().lock();
        try {
            records.clear();
        } finally {
            lock.writeLock().unlock();
        }
    }
}
