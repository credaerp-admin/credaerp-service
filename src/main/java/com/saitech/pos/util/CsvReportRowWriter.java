package com.saitech.pos.util;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class CsvReportRowWriter implements ReportRowWriter {
    private final BufferedWriter writer;

    public CsvReportRowWriter(Path target) throws IOException {
        this.writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8);
    }

    @Override
    public void writeHeader(List<String> headers) throws IOException {
        writeRow(headers);
    }

    @Override
    public void writeRow(List<String> row) throws IOException {
        writer.write(GstCompliancePackExporter.toCsvLine(row));
        writer.newLine();
    }

    @Override
    public void close() throws IOException {
        writer.close();
    }
}
