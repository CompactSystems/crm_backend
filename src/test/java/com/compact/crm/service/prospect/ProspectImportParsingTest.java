package com.compact.crm.service.prospect;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// File reading, header mapping, the company-sheet join and row validation.
// All data is made up.
class ProspectImportParsingTest {

    // sheet name -> rows; Numbers are written as numeric cells
    static byte[] xlsx(Map<String, List<List<Object>>> sheets) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (Map.Entry<String, List<List<Object>>> e : sheets.entrySet()) {
                Sheet sheet = workbook.createSheet(e.getKey());
                for (int r = 0; r < e.getValue().size(); r++) {
                    Row row = sheet.createRow(r);
                    List<Object> values = e.getValue().get(r);
                    for (int c = 0; c < values.size(); c++) {
                        if (values.get(c) instanceof Number n) {
                            row.createCell(c).setCellValue(n.doubleValue());
                        } else if (values.get(c) != null) {
                            row.createCell(c).setCellValue(values.get(c).toString());
                        }
                    }
                }
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static byte[] csv(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static ProspectRowParser.Result parseCsv(String text) {
        SpreadsheetReader.Sheet sheet = SpreadsheetReader.read("a.csv", csv(text)).get(0);
        return ProspectRowParser.parse(sheet, ProspectRowParser.resolveMapping(
                ProspectField.suggest(sheet.headers(), false), sheet, false), null, Map.of(), "Generic");
    }

    @Test
    void apolloHeadings_areRecognised_andCorporatePhoneIsACompanyPhone() {

        List<String> headers = List.of("First Name", "Last Name", "Title", "Company Name", "Email", "Email Status",
                "Seniority", "Departments", "Work Direct Phone", "Mobile Phone", "Corporate Phone",
                "Person Linkedin Url", "Website", "Company Linkedin Url", "Industry", "City", "State", "Country");

        Map<String, Integer> mapping = ProspectField.suggest(headers, false);

        assertThat(mapping).containsEntry("jobTitle", 2).containsEntry("workPhone", 8)
                .containsEntry("mobilePhone", 9).containsEntry("companyPhone", 10)
                .containsEntry("linkedinUrl", 11).containsEntry("companyWebsite", 12)
                .containsEntry("department", 7).containsEntry("emailStatus", 5);
        assertThat(mapping.values()).doesNotHaveDuplicates();
    }

    @Test
    void prospeoHeadings_areRecognised() {

        List<String> headers = List.of("First name", "Last name", "Full name", "Person LinkedIn URL", "Email",
                "Email status", "Mobile", "Mobile status", "Company name", "Company industry", "Company website",
                "Job title", "Job department", "Job seniority", "Person country", "Person state", "Person city",
                "Company HQ Phone", "Company LinkedIn URL", "Company city", "Company description");

        Map<String, Integer> mapping = ProspectField.suggest(headers, false);

        assertThat(mapping).containsEntry("fullName", 2).containsEntry("mobilePhone", 6)
                .containsEntry("industry", 9).containsEntry("jobTitle", 11).containsEntry("seniority", 13)
                .containsEntry("city", 16).containsEntry("companyPhone", 17)
                .containsEntry("companyLinkedinUrl", 18).containsEntry("companyCity", 19)
                .doesNotContainKey("workPhone");
    }

    @Test
    void anUnknownProvider_canBeMappedByHand_andUnmappedColumnsAreKept() {

        SpreadsheetReader.Sheet sheet = SpreadsheetReader.read("x.csv",
                csv("Who,Firm,Badge\nAsha Rao,Acme,gold\n")).get(0);
        assertThat(ProspectField.suggest(sheet.headers(), false)).isEmpty();

        ProspectRowParser.ParsedRow row = ProspectRowParser.parse(sheet, ProspectRowParser.resolveMapping(
                Map.of("fullName", 0, "companyName", 1), sheet, false), null, Map.of(), "SomeSite").rows().get(0);

        assertThat(row.valid()).isTrue();
        assertThat(row.prospect().getFullName()).isEqualTo("Asha Rao");
        assertThat(row.prospect().getProvider()).isEqualTo("SomeSite");
        assertThat(row.prospect().getSourceData()).isEqualTo("{\"Badge\":\"gold\"}");
        assertThat(row.prospect().getEmail()).isNull();
    }

    @Test
    void csv_handlesBom_quotes_blankRows_andKeepsFileRowNumbers() {

        ProspectRowParser.Result result = parseCsv(
                "﻿First Name,Last Name,Company Name\n\"Asha\",Rao,\"Acme, \"\"Pune\"\"\"\n,,\nRavi,Iyer,Beta\n");

        assertThat(result.rows()).extracting(ProspectRowParser.ParsedRow::rowNumber).containsExactly(2, 4);
        assertThat(result.rows().get(0).prospect().getCompanyName()).isEqualTo("Acme, \"Pune\"");
    }

    @Test
    void csv_savedByExcelInWindows1252_isDecoded() {
        byte[] bytes = "Name,Company\nJosé N,Acme\n".getBytes(Charset.forName("windows-1252"));
        assertThat(SpreadsheetReader.read("a.csv", bytes).get(0).rows().get(0).cells().get(0)).isEqualTo("José N");
    }

    @Test
    void invalidRows_sayWhy_andAMissingEmailIsFine() {

        List<ProspectRowParser.ParsedRow> rows = parseCsv("Full Name,Company Name,Email,Person Linkedin Url\n"
                + "No Email,Acme,,\n"
                + ",Acme,a@x.com,\n"
                + "Only Name,,,\n"
                + "Bad Mail,Acme,not-an-email,\n"
                + "Link Only,,,https://www.linkedin.com/in/link-only\n").rows();

        assertThat(rows.get(0).valid()).isTrue();
        assertThat(rows.get(1).errors()).contains("No person name.");
        assertThat(rows.get(2).errors()).anyMatch(e -> e.startsWith("Needs a company name"));
        assertThat(rows.get(3).errors()).contains("Email is not a valid address.");
        assertThat(rows.get(4).valid()).isTrue();
    }

    @Test
    void maskedPhones_andBadSecondaryEmails_areNotStoredAsContactDetails() {

        ProspectRowParser.ParsedRow row = parseCsv(
                "Full Name,Company Name,Mobile,Secondary Email\nAsha Rao,Acme,98******10,nope\n").rows().get(0);

        assertThat(row.valid()).isTrue();
        assertThat(row.prospect().getMobilePhone()).isNull();
        assertThat(row.prospect().getSecondaryEmail()).isNull();
        assertThat(row.prospect().getSourceData()).contains("98******10").contains("nope");
        assertThat(row.warnings()).hasSize(2);
    }

    @Test
    void xlsx_numericPhones_stayPlainDigits_andTheCompanySheetFillsOnlyBlanks() {

        byte[] file = xlsx(new java.util.LinkedHashMap<>(Map.of(
                "People", List.of(
                        List.of("First Name", "Last Name", "Company Name", "Work Direct Phone", "Industry"),
                        List.of("Asha", "Rao", "Acme  Industries", 919876543210L, ""),
                        List.of("Ravi", "Iyer", "Unknown Co", 9876543211L, "Own value"),
                        List.of("Mina", "Das", "Twice Ltd", "", "")),
                "Company Details", List.of(
                        List.of("Company Name", "Sector", "Why UPS Fits"),
                        List.of("acme industries", "Manufacturing", "Critical lines"),
                        List.of("Twice Ltd", "A", "one"),
                        List.of("Twice Ltd", "B", "two")))));

        List<SpreadsheetReader.Sheet> sheets = SpreadsheetReader.read("book.xlsx", file);
        SpreadsheetReader.Sheet people = sheets.stream().filter(s -> s.name().equals("People")).findFirst().orElseThrow();
        SpreadsheetReader.Sheet companies = sheets.stream().filter(s -> s != people).findFirst().orElseThrow();

        ProspectRowParser.Result result = ProspectRowParser.parse(
                people, ProspectRowParser.resolveMapping(ProspectField.suggest(people.headers(), false), people, false),
                companies, ProspectRowParser.resolveMapping(
                        ProspectField.suggest(companies.headers(), true), companies, true), "Apollo");

        var asha = result.rows().get(0).prospect();
        assertThat(asha.getWorkPhone()).isEqualTo("919876543210");
        assertThat(asha.getIndustry()).isEqualTo("Manufacturing");
        assertThat(asha.getFitNotes()).isEqualTo("Critical lines");
        assertThat(result.rows().get(1).prospect().getIndustry()).isEqualTo("Own value");
        assertThat(result.rows().get(1).prospect().getFitNotes()).isNull();
        // two disagreeing company rows: neither is attached
        assertThat(result.rows().get(2).prospect().getIndustry()).isNull();
        assertThat(result.rows().get(2).warnings()).anyMatch(w -> w.contains("conflicting"));
        assertThat(result.companyJoin()).isEqualTo(new ProspectRowParser.CompanyJoin(1, 1, 1));
    }

    @Test
    void unsupportedMalformedAndOversizedFiles_areRefused() {

        assertThatThrownBy(() -> SpreadsheetReader.read("a.xls", csv("a\nb\n")))
                .hasMessageContaining("Unsupported file type");
        assertThatThrownBy(() -> SpreadsheetReader.read("a.xlsx", csv("a\nb\n")))
                .hasMessageContaining("not a valid .xlsx");
        assertThatThrownBy(() -> SpreadsheetReader.read("a.xlsx", new byte[]{'P', 'K', 3, 4, 1, 2, 3}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpreadsheetReader.read("a.csv", new byte[]{'a', 0, 'b'}))
                .hasMessageContaining("not a text CSV");
        assertThatThrownBy(() -> SpreadsheetReader.read("a.csv", csv("a,b\n\"unterminated,1\n")))
                .hasMessageContaining("malformed");
        assertThatThrownBy(() -> SpreadsheetReader.read("a.csv", csv("Name,Company\n")))
                .hasMessageContaining("no data rows");
        assertThatThrownBy(() -> SpreadsheetReader.read("a.csv", new byte[0])).hasMessageContaining("empty");
        assertThatThrownBy(() -> SpreadsheetReader.read("a.csv", new byte[SpreadsheetReader.MAX_BYTES + 1]))
                .hasMessageContaining("5 MB");
    }

    @Test
    void rowAndColumnLimits_areEnforced() {

        String rows = "Name,Company\n" + "A B,C\n".repeat(SpreadsheetReader.MAX_ROWS + 1);
        assertThatThrownBy(() -> SpreadsheetReader.read("a.csv", csv(rows))).hasMessageContaining("data rows");

        String columns = "x,".repeat(SpreadsheetReader.MAX_COLUMNS) + "y\n1\n";
        assertThatThrownBy(() -> SpreadsheetReader.read("a.csv", csv(columns))).hasMessageContaining("columns");

        List<Object> wide = java.util.Collections.nCopies(SpreadsheetReader.MAX_COLUMNS + 1, (Object) "h");
        assertThatThrownBy(() -> SpreadsheetReader.read("a.xlsx", xlsx(Map.of("S", List.of(wide, wide)))))
                .hasMessageContaining("columns");
    }

    @Test
    void aColumnCannotBeMappedTwice_andANameColumnIsRequired() {

        SpreadsheetReader.Sheet sheet = SpreadsheetReader.read("a.csv", csv("A,B\n1,2\n")).get(0);

        assertThatThrownBy(() -> ProspectRowParser.resolveMapping(Map.of("fullName", 0, "email", 0), sheet, false))
                .hasMessageContaining("two fields");
        assertThatThrownBy(() -> ProspectRowParser.resolveMapping(Map.of("fullName", 9), sheet, false))
                .hasMessageContaining("outside");
        assertThatThrownBy(() -> ProspectRowParser.resolveMapping(Map.of("nope", 0), sheet, false))
                .hasMessageContaining("Unknown field");
        assertThatThrownBy(() -> ProspectRowParser.parse(sheet,
                ProspectRowParser.resolveMapping(Map.of("companyName", 0), sheet, false), null, Map.of(), "G"))
                .hasMessageContaining("name column");
    }
}
