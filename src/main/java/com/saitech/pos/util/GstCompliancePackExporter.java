package com.saitech.pos.util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class GstCompliancePackExporter {

    public record CsvExport(String fileName, List<String> headers, List<List<String>> rows) {}

    private GstCompliancePackExporter() {
    }

    public static void exportZip(File target, String manifestContents, List<CsvExport> exports) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(target);
             ZipOutputStream zos = new ZipOutputStream(fos, StandardCharsets.UTF_8)) {
            writeTextEntry(zos, "manifest.txt", manifestContents);
            for (CsvExport export : exports) {
                writeCsvEntry(zos, export);
            }
        }
    }

    private static void writeCsvEntry(ZipOutputStream zos, CsvExport export) throws IOException {
        zos.putNextEntry(new ZipEntry(export.fileName()));
        Writer writer = new OutputStreamWriter(zos, StandardCharsets.UTF_8);
        writer.write(toCsvLine(export.headers()));
        writer.write(System.lineSeparator());
        for (List<String> row : export.rows()) {
            writer.write(toCsvLine(row));
            writer.write(System.lineSeparator());
        }
        writer.flush();
        zos.closeEntry();
    }

    private static void writeTextEntry(ZipOutputStream zos, String entryName, String contents) throws IOException {
        zos.putNextEntry(new ZipEntry(entryName));
        zos.write(contents.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static String toCsvLine(List<String> values) {
        return values.stream()
                .map(GstCompliancePackExporter::escapeCsv)
                .reduce((left, right) -> left + "," + right)
                .orElse("");
    }

    private static String escapeCsv(String value) {
        String safe = value == null ? "" : value;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
