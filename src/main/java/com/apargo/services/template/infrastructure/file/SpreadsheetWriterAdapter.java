package com.apargo.services.template.infrastructure.file;

import com.apargo.services.template.application.port.out.SpreadsheetWriterPort;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFCell;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * CSV and XLSX for {@link SpreadsheetWriterPort} (doc 93).
 *
 * <h2>CSV</h2>
 * UTF-8 with BOM, CRLF, RFC 4180 quoting and the formula guard of {@link CsvCells}. Date-times as
 * {@code yyyy-MM-dd HH:mm:ss}, which Excel recognises as dates when it opens the file.
 *
 * <h2>XLSX</h2>
 * POI's streaming {@link SXSSFWorkbook}: only the last {@value #WINDOW} rows stay in memory, the rest
 * go to a compressed temp file that is deleted when the sheet is closed. Text is always written as a
 * string cell, never a formula, so the CSV formula guard is not needed here. The header row is bold
 * and frozen. Column widths come from the header, because auto-sizing needs every row in memory.
 */
@Slf4j
@Component
public class SpreadsheetWriterAdapter implements SpreadsheetWriterPort {

    static final int WINDOW = 100;
    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String XLSX_TIME = "yyyy-mm-dd hh:mm:ss";
    private static final int MIN_WIDTH_CHARS = 12;
    private static final int MAX_WIDTH_CHARS = 40;

    @Override
    public Sheet open(Format format, OutputStream out, String sheetName, List<String> headers) throws IOException {
        return switch (format) {
            case CSV -> new CsvSheet(out, headers);
            case XLSX -> new XlsxSheet(out, sheetName, headers);
        };
    }

    // ── CSV ─────────────────────────────────────────────────────────────────

    private static final class CsvSheet implements Sheet {

        private final Writer writer;

        CsvSheet(OutputStream out, List<String> headers) throws IOException {
            this.writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            writer.write(CsvCells.BOM);
            row(headers);
        }

        @Override
        public void row(List<?> cells) throws IOException {
            for (int i = 0; i < cells.size(); i++) {
                if (i > 0) {
                    writer.write(',');
                }
                writer.write(CsvCells.cell(text(cells.get(i))));
            }
            writer.write(CsvCells.ROW_END);
        }

        @Override
        public void close() throws IOException {
            writer.flush();
        }

        private static String text(Object value) {
            if (value == null) {
                return null;
            }
            if (value instanceof LocalDateTime time) {
                return CSV_TIME.format(time);
            }
            return value.toString();
        }
    }

    // ── XLSX ────────────────────────────────────────────────────────────────

    private static final class XlsxSheet implements Sheet {

        private final OutputStream out;
        private final SXSSFWorkbook workbook;
        private final SXSSFSheet sheet;
        private final CellStyle timeStyle;
        private int next;

        XlsxSheet(OutputStream out, String sheetName, List<String> headers) {
            this.out = out;
            this.workbook = new SXSSFWorkbook(WINDOW);
            workbook.setCompressTempFiles(true);
            this.sheet = workbook.createSheet(sheetName);

            this.timeStyle = workbook.createCellStyle();
            timeStyle.setDataFormat(workbook.getCreationHelper().createDataFormat().getFormat(XLSX_TIME));

            Font bold = workbook.createFont();
            bold.setBold(true);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(bold);

            Row header = sheet.createRow(next++);
            for (int i = 0; i < headers.size(); i++) {
                header.createCell(i).setCellValue(headers.get(i));
                header.getCell(i).setCellStyle(headerStyle);
                int chars = Math.min(MAX_WIDTH_CHARS, Math.max(MIN_WIDTH_CHARS, headers.get(i).length() + 2));
                sheet.setColumnWidth(i, chars * 256);
            }
            sheet.createFreezePane(0, 1);
        }

        @Override
        public void row(List<?> cells) {
            Row row = sheet.createRow(next++);
            for (int i = 0; i < cells.size(); i++) {
                Object value = cells.get(i);
                if (value == null) {
                    continue;
                }
                SXSSFCell cell = (SXSSFCell) row.createCell(i);
                if (value instanceof Number number) {
                    cell.setCellValue(number.doubleValue());
                } else if (value instanceof LocalDateTime time) {
                    cell.setCellValue(time);
                    cell.setCellStyle(timeStyle);
                } else {
                    cell.setCellValue(value.toString());
                }
            }
        }

        @Override
        public void close() throws IOException {
            try {
                workbook.write(out);
                out.flush();
            } finally {
                // close() does not delete the temp files in POI 5.3; dispose() does.
                if (!workbook.dispose()) {
                    log.warn("Could not delete the temp files of an XLSX export");
                }
                workbook.close();
            }
        }
    }
}
