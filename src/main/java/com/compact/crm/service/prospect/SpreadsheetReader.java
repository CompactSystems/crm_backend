package com.compact.crm.service.prospect;

import com.compact.crm.service.backup.CsvReader;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

// Reads an uploaded .xlsx (streamed, not loaded as a whole workbook) or .csv
// into plain text cells, enforcing the import limits while it reads. The file
// type is decided by the CONTENT and must agree with the extension.
public final class SpreadsheetReader {

    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final int MAX_ROWS = 5_000;
    public static final int MAX_COLUMNS = 200;
    public static final int MAX_SHEETS = 10;
    public static final int MAX_CELL_CHARS = 32_767;
    // guards against a small .xlsx that expands to an enormous amount of XML
    private static final long MAX_UNZIPPED_BYTES = 60L * 1024 * 1024;

    // rowNumber is the 1-based row in the file, as a spreadsheet shows it.
    public record Row(int rowNumber, List<String> cells) {
        public String cell(Integer index) {
            if (index == null || index < 0 || index >= cells.size()) {
                return null;
            }
            String v = cells.get(index);
            return v == null || v.isBlank() ? null : v.trim();
        }

        boolean blank() {
            return cells.stream().allMatch(c -> c == null || c.isBlank());
        }
    }

    // headers: the first non-blank row. rows: the non-blank rows after it.
    public record Sheet(String name, List<String> headers, List<Row> rows) {
    }

    private SpreadsheetReader() {
    }

    public static List<Sheet> read(String fileName, byte[] content) {

        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("The file is empty.");
        }

        if (content.length > MAX_BYTES) {
            throw new IllegalArgumentException("The file is larger than the 5 MB import limit.");
        }

        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        boolean zip = content.length > 3 && content[0] == 'P' && content[1] == 'K' && content[2] == 3 && content[3] == 4;

        List<Sheet> sheets;

        if (name.endsWith(".xlsx")) {
            if (!zip) {
                throw new IllegalArgumentException("This is not a valid .xlsx file.");
            }
            sheets = readXlsx(content);
        } else if (name.endsWith(".csv")) {
            if (zip || containsNul(content)) {
                throw new IllegalArgumentException("This is not a text CSV file.");
            }
            sheets = readCsv(content);
        } else {
            throw new IllegalArgumentException("Unsupported file type. Upload an .xlsx or .csv file.");
        }

        if (sheets.stream().allMatch(s -> s.rows().isEmpty())) {
            throw new IllegalArgumentException("The file has no data rows below its heading row.");
        }

        return sheets;
    }

    private static boolean containsNul(byte[] content) {
        for (byte b : content) {
            if (b == 0) {
                return true;
            }
        }
        return false;
    }

    // ---- CSV -----------------------------------------------------------------

    private static List<Sheet> readCsv(byte[] content) {

        String text = decode(content);

        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }

        Collector collector = new Collector("CSV");

        try {
            CsvReader reader = new CsvReader(new StringReader(text));
            int rowNumber = 0;
            for (List<String> record = reader.next(); record != null; record = reader.next()) {
                collector.add(++rowNumber, record);
            }
        } catch (CsvReader.CsvFormatException e) {
            throw new IllegalArgumentException("The CSV file is malformed: " + e.getMessage() + ".");
        } catch (IOException e) {
            throw new IllegalArgumentException("The CSV file could not be read.");
        }

        return List.of(collector.toSheet());
    }

    // UTF-8, or Windows-1252 (what Excel writes for a plain "CSV") when the
    // bytes are not valid UTF-8.
    private static String decode(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException e) {
            return new String(content, Charset.forName("windows-1252"));
        }
    }

    // ---- XLSX ----------------------------------------------------------------

    private static List<Sheet> readXlsx(byte[] content) {

        checkUnzippedSize(content);

        try (OPCPackage pkg = OPCPackage.open(new ByteArrayInputStream(content))) {

            XSSFReader reader = new XSSFReader(pkg);
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(pkg);
            StylesTable styles = reader.getStylesTable();
            DataFormatter formatter = plainNumberFormatter();

            List<Sheet> sheets = new ArrayList<>();
            XSSFReader.SheetIterator iterator = (XSSFReader.SheetIterator) reader.getSheetsData();

            while (iterator.hasNext()) {
                try (InputStream stream = iterator.next()) {

                    if (sheets.size() >= MAX_SHEETS) {
                        throw new IllegalArgumentException("The workbook has more than " + MAX_SHEETS + " sheets.");
                    }

                    Collector collector = new Collector(iterator.getSheetName());
                    XMLReader parser = XMLHelper.newXMLReader();
                    parser.setContentHandler(new XSSFSheetXMLHandler(
                            styles, null, strings, new Handler(collector), formatter, false));
                    parser.parse(new InputSource(stream));
                    sheets.add(collector.toSheet());
                }
            }

            return sheets;

        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("The .xlsx file is damaged or not an Excel workbook.");
        }
    }

    private static void checkUnzippedSize(byte[] content) {

        long total = 0;
        byte[] buffer = new byte[16 * 1024];

        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                for (int n = zip.read(buffer); n >= 0; n = zip.read(buffer)) {
                    total += n;
                    if (total > MAX_UNZIPPED_BYTES) {
                        throw new IllegalArgumentException("The workbook is too large when unpacked.");
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("The .xlsx file is damaged.");
        }
    }

    // Long numbers (phone numbers typed as numbers) stay plain digits instead of
    // Excel's 9.19877E+11 display form.
    private static DataFormatter plainNumberFormatter() {
        return new DataFormatter(Locale.UK) {
            @Override
            public String formatRawCellContents(double value, int formatIndex, String format) {
                if ((format == null || format.equalsIgnoreCase("General") || format.equals("@"))
                        && value == Math.rint(value) && !Double.isInfinite(value)) {
                    return BigDecimal.valueOf(value).setScale(0, java.math.RoundingMode.UNNECESSARY).toPlainString();
                }
                return super.formatRawCellContents(value, formatIndex, format);
            }
        };
    }

    private static final class Handler implements XSSFSheetXMLHandler.SheetContentsHandler {

        private final Collector collector;
        private List<String> cells;
        private int rowNumber;

        private Handler(Collector collector) {
            this.collector = collector;
        }

        @Override
        public void startRow(int rowIndex) {
            rowNumber = rowIndex + 1;
            cells = new ArrayList<>();
        }

        @Override
        public void endRow(int rowIndex) {
            collector.add(rowNumber, cells);
        }

        @Override
        public void cell(String reference, String value, XSSFComment comment) {

            int column = reference == null ? cells.size() : new CellReference(reference).getCol();

            if (column >= MAX_COLUMNS) {
                if (value != null && !value.isBlank()) {
                    throw tooManyColumns();
                }
                return;
            }

            while (cells.size() < column) {
                cells.add(null);
            }

            cells.add(value);
        }
    }

    private static IllegalArgumentException tooManyColumns() {
        return new IllegalArgumentException("The file has more than " + MAX_COLUMNS + " columns.");
    }

    // Applies the limits as rows arrive, so reading stops as soon as one is hit.
    private static final class Collector {

        private final String name;
        private List<String> headers;
        private final List<Row> rows = new ArrayList<>();

        private Collector(String name) {
            this.name = name;
        }

        void add(int rowNumber, List<String> cells) {

            Row row = new Row(rowNumber, cells);

            if (row.blank()) {
                return;
            }

            if (cells.size() > MAX_COLUMNS) {
                throw tooManyColumns();
            }

            if (cells.stream().anyMatch(c -> c != null && c.length() > MAX_CELL_CHARS)) {
                throw new IllegalArgumentException("Row " + rowNumber + " has a cell that is too long.");
            }

            if (headers == null) {
                headers = cells.stream().map(c -> c == null ? "" : c.trim()).toList();
                return;
            }

            if (rows.size() >= MAX_ROWS) {
                throw new IllegalArgumentException("A sheet has more than " + MAX_ROWS
                        + " data rows. Split the file and import it in parts.");
            }

            rows.add(row);
        }

        Sheet toSheet() {
            return new Sheet(name, headers == null ? List.of() : headers, rows);
        }
    }
}
