package com.saitech.pos.util;

import java.io.IOException;
import java.util.List;

/**
 * Sink used by memory-safe reports. Implementations may write CSV, PDF table
 * pages, or streaming Excel rows without retaining the full report in heap.
 */
public interface ReportRowWriter extends AutoCloseable {
    void writeHeader(List<String> headers) throws IOException;
    void writeRow(List<String> row) throws IOException;

    @Override
    void close() throws IOException;
}
