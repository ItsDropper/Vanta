package dev.itsdropper.vanta.launcher.instance;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Runs downloads side by side; the first failure stops the rest and is rethrown as it happened. */
final class ParallelDownloads {
    private ParallelDownloads() {
    }

    static void run(List<Callable<Void>> downloads, int threads) throws Exception {
        if (downloads.isEmpty()) return;
        ExecutorService executor = Executors.newFixedThreadPool(Math.max(1, Math.min(threads, downloads.size())));
        try {
            CompletionService<Void> completed = new ExecutorCompletionService<>(executor);
            downloads.forEach(completed::submit);
            for (int remaining = downloads.size(); remaining > 0; remaining--) {
                try {
                    completed.take().get();
                } catch (ExecutionException failure) {
                    if (failure.getCause() instanceof Exception cause) throw cause;
                    throw failure;
                }
            }
        } finally {
            executor.shutdownNow();
            // A failed install is cleaned up by the caller, so no worker may still be writing.
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }
    }
}
