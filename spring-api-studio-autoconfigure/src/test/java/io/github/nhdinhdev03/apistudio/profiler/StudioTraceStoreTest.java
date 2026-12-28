package io.github.nhdinhdev03.apistudio.profiler;

import io.github.nhdinhdev03.apistudio.model.ApiTraceRecord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class StudioTraceStoreTest {

    @Test
    void evictsOldestRecordsInO1OrderAndClampsMinimumCapacity() {
        StudioTraceStore store = new StudioTraceStore(3); // clamped to 10
        for (int i = 1; i <= 14; i++) {
            store.record(trace("tr-" + i));
        }

        List<ApiTraceRecord> recent = store.listRecent(50);
        assertThat(recent).hasSize(10);
        assertThat(recent.get(0).traceId()).isEqualTo("tr-14");
        assertThat(recent.get(9).traceId()).isEqualTo("tr-5");
        assertThat(store.findById("tr-1")).isEmpty();
        assertThat(store.findById("tr-4")).isEmpty();
        assertThat(store.findById("tr-5")).isPresent();
    }

    @Test
    void updatingExistingIdMovesRecordToNewestWithoutDuplicates() {
        StudioTraceStore store = new StudioTraceStore(10);
        store.record(trace("a", 200));
        store.record(trace("b", 200));
        store.record(trace("c", 200));
        store.record(trace("a", 201));

        List<ApiTraceRecord> recent = store.listRecent(10);
        assertThat(recent).extracting(ApiTraceRecord::traceId).containsExactly("a", "c", "b");
        assertThat(recent.get(0).status()).isEqualTo(201);
    }

    @Test
    void handlesFindByIdEdgeCasesListLimitAndAtomicClear() {
        StudioTraceStore store = new StudioTraceStore(10);
        store.record(null);
        store.record(trace(null));
        assertThat(store.findById(null)).isEmpty();
        assertThat(store.findById("   ")).isEmpty();
        assertThat(store.listRecent(5)).isEmpty();

        store.record(trace("t1"));
        store.record(trace("t2"));
        store.record(trace("t3"));
        assertThat(store.listRecent(0)).extracting(ApiTraceRecord::traceId).containsExactly("t3");
        assertThat(store.listRecent(2)).extracting(ApiTraceRecord::traceId).containsExactly("t3", "t2");

        store.clear();
        assertThat(store.listRecent(10)).isEmpty();
        assertThat(store.findById("t1")).isEmpty();
    }

    @Test
    void remainsConsistentUnderSixteenThreadConcurrentReadsWritesAndClears() throws Exception {
        StudioTraceStore store = new StudioTraceStore(50);
        int threads = 16;
        int iterations = 150;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        String id = "t" + tid + "-i" + i;
                        store.record(trace(id, 200 + (i % 5)));
                        store.findById(id);
                        if (i % 10 == 0) {
                            List<ApiTraceRecord> snap = store.listRecent(25);
                            assertThat(snap.size()).isLessThanOrEqualTo(25);
                        }
                        if (tid == 0 && i % 50 == 0) {
                            store.clear();
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }

        List<ApiTraceRecord> finalRecent = store.listRecent(100);
        assertThat(finalRecent.size()).isLessThanOrEqualTo(50);
        assertThat(finalRecent.stream().map(ApiTraceRecord::traceId).distinct().count())
                .isEqualTo(finalRecent.size());
    }

    private ApiTraceRecord trace(String id) {
        return trace(id, 200);
    }

    private ApiTraceRecord trace(String id, int status) {
        return new ApiTraceRecord(
                id, "GET", "/test", null, status, 1.5, "2026-12-28T00:00:00Z",
                0, 0.0, 0, false, List.of(), List.of()
        );
    }
}
