package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;

import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Thread-safe bounded ring buffer storing recent API trace records in memory.
 */
public class StudioTraceStore {

    private final int maxTraces;
    private final Deque<String> order = new ConcurrentLinkedDeque<>();
    private final ConcurrentHashMap<String, ApiTraceRecord> records = new ConcurrentHashMap<>();

    public StudioTraceStore(int maxTraces) {
        this.maxTraces = Math.max(10, maxTraces);
    }

    public void record(ApiTraceRecord trace) {
        if (trace == null || trace.traceId() == null) {
            return;
        }
        String id = trace.traceId();
        ApiTraceRecord previous = records.put(id, trace);
        if (previous != null) {
            order.remove(id);
        }
        order.addFirst(id);
        trim();
    }

    public Optional<ApiTraceRecord> findById(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(records.get(traceId));
    }

    public List<ApiTraceRecord> listRecent(int limit) {
        int capped = Math.max(1, Math.min(limit, maxTraces));
        List<ApiTraceRecord> result = new ArrayList<>();
        for (String id : order) {
            if (result.size() >= capped) {
                break;
            }
            ApiTraceRecord record = records.get(id);
            if (record != null) {
                result.add(record);
            }
        }
        return result;
    }

    public void clear() {
        order.clear();
        records.clear();
    }

    private void trim() {
        while (order.size() > maxTraces) {
            String evicted = order.pollLast();
            if (evicted != null) {
                records.remove(evicted);
            }
        }
    }
}
