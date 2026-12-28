package io.github.nhdinhdev03.apistudio.profiler;

import org.springframework.core.task.TaskDecorator;

/**
 * Spring {@link TaskDecorator} that propagates the active {@link StudioTraceContext} across
 * {@code @Async} and {@link org.springframework.core.task.TaskExecutor} threads.
 */
public class StudioTraceTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        StudioTraceContext captured = StudioTraceContextHolder.get();
        if (captured == null) {
            return runnable;
        }
        return () -> {
            StudioTraceContext previous = StudioTraceContextHolder.swap(captured);
            try {
                runnable.run();
            } finally {
                StudioTraceContextHolder.swap(previous);
            }
        };
    }
}
