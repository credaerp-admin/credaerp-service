package com.saitech.pos.util.print;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Centralizes PDF export work on a dedicated low-priority worker and warms PDFBox
 * font discovery once in the background so the first export does not pay the
 * full font-cache initialization cost on the user's action path.
 */
public final class PdfExportRuntime {
    private static final Logger logger = LoggerFactory.getLogger(PdfExportRuntime.class);
    private static final AtomicBoolean warmupScheduled = new AtomicBoolean(false);
    private static final AtomicBoolean warmupComplete = new AtomicBoolean(false);
    private static final AtomicBoolean warmupSucceeded = new AtomicBoolean(false);
    private static final ExecutorService pdfExecutor = Executors.newSingleThreadExecutor(new PdfThreadFactory());

    private PdfExportRuntime() {
    }

    public static void warmUpAsync() {
        if (!warmupScheduled.compareAndSet(false, true)) {
            return;
        }

        pdfExecutor.execute(() -> {
            long start = System.currentTimeMillis();
            try {
                logger.info("Warming PDF export runtime");
                PdfFontSupport.preload();
                warmupSucceeded.set(true);
                logger.info("PDF export runtime warmed in {} ms", System.currentTimeMillis() - start);
            } catch (Exception e) {
                logger.warn("PDF export runtime warm-up failed. Export will retry on demand.", e);
            } finally {
                warmupComplete.set(true);
            }
        });
    }

    public static void executeExport(String description, Runnable task) {
        if (!warmupScheduled.get()) {
            warmUpAsync();
        }

        pdfExecutor.execute(() -> {
            if (!warmupComplete.get()) {
                // If a warm-up is already queued ahead of this export, this block is reached only
                // when warm-up was skipped or failed earlier. Retrying here keeps the export path safe.
                ensureWarm();
            } else if (!warmupSucceeded.get()) {
                ensureWarm();
            }

            try {
                task.run();
            } catch (RuntimeException e) {
                logger.error("PDF export task failed for {}", description, e);
                throw e;
            }
        });
    }

    private static void ensureWarm() {
        long start = System.currentTimeMillis();
        try {
            PdfFontSupport.preload();
            warmupSucceeded.set(true);
            logger.info("PDF export runtime initialized on demand in {} ms", System.currentTimeMillis() - start);
        } catch (Exception e) {
            logger.warn("PDF export runtime on-demand initialization failed", e);
        } finally {
            warmupComplete.set(true);
            warmupScheduled.set(true);
        }
    }

    private static final class PdfThreadFactory implements ThreadFactory {
        private final AtomicInteger threadNumber = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "PdfWorker-" + threadNumber.getAndIncrement());
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        }
    }
}
