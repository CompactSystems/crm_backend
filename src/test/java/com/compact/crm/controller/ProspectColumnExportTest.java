package com.compact.crm.controller;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// Prospects export with the table's column keys (`columns=`): the workbook
// holds exactly those columns, in that order, for the right rows. Made-up data.
class ProspectColumnExportTest extends ProspectTestSupport {

    private static final String TWO =
            HEADER
            + "Asha,Rao,Facility Manager,Acme,asha@acme.test,9876500101,,022 4000 1000,Pune,Maharashtra\n"
            + "Noor,Khan,Engineer,Beta Works,noor@beta.test,,,,Mumbai,Maharashtra\n";

    private record Sheetful(String name, List<List<String>> rows) {
        List<String> headers() {
            return rows.get(0);
        }
    }

    private Sheetful xlsx(Reply reply) throws IOException {
        assertThat(reply.status()).isEqualTo(200);
        byte[] bytes = reply.result().getResponse().getContentAsByteArray();
        // a genuine OOXML package, not CSV text under another name
        assertThat(bytes[0]).isEqualTo((byte) 'P');
        assertThat(bytes[1]).isEqualTo((byte) 'K');
        try (XSSFWorkbook book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = book.getSheetAt(0);
            List<List<String>> rows = new ArrayList<>();
            for (int r = 0; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                List<String> cells = new ArrayList<>();
                for (int c = 0; c < row.getLastCellNum(); c++) {
                    var cell = row.getCell(c);
                    cells.add(cell == null ? "" : cell.getCellType() == org.apache.poi.ss.usermodel.CellType.NUMERIC
                            ? String.valueOf(cell.getLocalDateTimeCellValue()) : cell.getStringCellValue());
                }
                rows.add(cells);
            }
            return new Sheetful(sheet.getSheetName(), rows);
        }
    }

    private Sheetful export(String query) throws IOException {
        return xlsx(call(get("/api/prospects/export" + query), admin, null));
    }

    @Test
    void oneColumn_givesExactlyOneColumn() throws Exception {
        importCsv(TWO);
        Sheetful s = export("?columns=company&sortBy=name&sortDir=asc");
        assertThat(s.name()).isEqualTo("Prospects");
        assertThat(s.rows()).containsExactly(List.of("Company"), List.of("Acme"), List.of("Beta Works"));
    }

    @Test
    void twoColumns_keepTheRequestedOrder_andMapHeadersToValues() throws Exception {
        importCsv(TWO);
        Sheetful s = export("?columns=email,name&sortBy=name&sortDir=asc");
        assertThat(s.rows()).containsExactly(
                List.of("Email", "Name"),
                List.of("asha@acme.test", "Asha Rao"),
                List.of("noor@beta.test", "Noor Khan"));
    }

    @Test
    void anySubset_excludesEverythingElse_includingStatusIdsAndTimestamps() throws Exception {
        importCsv(TWO);
        Sheetful s = export("?columns=city,phone,jobTitle&sortBy=name&sortDir=asc");
        assertThat(s.headers()).containsExactly("City", "Phone", "Job Title");
        assertThat(s.rows().get(1)).containsExactly("Pune", "9876500101", "Facility Manager");
        // Noor has no phone: an empty cell, not a shifted row
        assertThat(s.rows().get(2)).containsExactly("Mumbai", "", "Engineer");
    }

    @Test
    void everyTableColumn_canBeExportedTogether_inTableOrder() throws Exception {
        importCsv(TWO);
        String all = "name,jobTitle,company,email,phone,linkedin,status,assignedEmployee,lastContacted,nextAction,"
                + "provider,seniority,department,industry,city,state,country,createdAt";
        Sheetful s = export("?columns=" + all);
        assertThat(s.headers()).containsExactly("Name", "Job Title", "Company", "Email", "Phone", "LinkedIn",
                "Status", "Assigned Employee", "Last Contacted", "Next Action", "Source", "Seniority",
                "Department", "Industry", "City", "State", "Country", "Imported Date");
        assertThat(s.rows()).hasSize(3);
    }

    @Test
    void repeatedKeys_areWrittenOnce() throws Exception {
        importCsv(TWO);
        assertThat(export("?columns=name,name,email").headers()).containsExactly("Name", "Email");
    }

    @Test
    void noColumnsParameter_stillGivesTheFullDefaultFile() throws Exception {
        importCsv(TWO);
        Sheetful s = export("");
        assertThat(s.headers()).hasSize(ProspectController.DEFAULT_EXPORT_COLUMNS.size())
                .startsWith("Name", "Job Title", "Seniority").contains("Direct Phone", "Mobile Phone");
    }

    @Test
    void emptyOrBlankColumnSelection_isRefused_notSilentlyReplacedByDefaults() throws Exception {
        importCsv(TWO);
        assertThat(call(get("/api/prospects/export?columns="), admin, null).status()).isEqualTo(400);
        assertThat(call(get("/api/prospects/export?columns=%20,%20"), admin, null).status()).isEqualTo(400);
    }

    @Test
    void unsupportedKeys_cannotBeExported_throughAManipulatedRequest() throws Exception {
        importCsv(TWO);
        for (String bad : List.of("password", "id", "version", "assignedEmployee.password", "name,password",
                "getId", "NAME")) {
            Reply r = call(get("/api/prospects/export?columns=" + bad), admin, null);
            assertThat(r.status()).as(bad).isEqualTo(400);
        }
    }

    @Test
    void columnChoice_respectsSearchFiltersAndSelection() throws Exception {
        importCsv(TWO);
        Long noor = prospectNamed("Noor Khan").getId();

        // filter
        assertThat(export("?columns=name&company=acme").rows())
                .containsExactly(List.of("Name"), List.of("Asha Rao"));
        // search
        assertThat(export("?columns=name&search=beta").rows())
                .containsExactly(List.of("Name"), List.of("Noor Khan"));
        // selected rows only
        assertThat(export("?columns=name,city&ids=" + noor).rows())
                .containsExactly(List.of("Name", "City"), List.of("Noor Khan", "Mumbai"));
        // everything matching, minus the unticked ones
        assertThat(export("?columns=name&excludeIds=" + noor).rows())
                .containsExactly(List.of("Name"), List.of("Asha Rao"));
        // POST form body for a large selection behaves the same
        Reply posted = call(post("/api/prospects/export?columns=name")
                .contentType("application/x-www-form-urlencoded").param("ids", String.valueOf(noor)), admin, null);
        assertThat(xlsx(posted).rows()).containsExactly(List.of("Name"), List.of("Noor Khan"));
    }

    @Test
    void columnChoice_isNotPagedAndIgnoresPageParameters() throws Exception {
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 0; i < 60; i++) {
            csv.append("P").append(i).append(",Test,Eng,Gamma,p").append(i).append("@g.test,,,,,\n");
        }
        importCsv(csv.toString());
        // the list pages at 50 by default; the export is every matching row
        assertThat(export("?columns=name&page=0&size=10").rows()).hasSize(61);
    }

    @Test
    void csvFormat_followsTheSameColumns_andStillNeutralisesFormulas() throws Exception {
        importCsv(HEADER + "Asha,Rao,=HYPERLINK(1),Acme,asha@acme.test,,,,,\n");
        String csv = call(get("/api/prospects/export?format=csv&columns=jobTitle,name"), admin, null)
                .result().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).contains("Job Title,Name").contains("'=HYPERLINK(1),Asha Rao").doesNotContain("Company");
    }

    @Test
    void adminAndEmployee_canExport_managerAndAnonymousCannot() throws Exception {
        importCsv(TWO);
        for (var who : List.of(admin, staff)) {
            assertThat(xlsx(call(get("/api/prospects/export?columns=name"), who, null)).rows()).hasSize(3);
        }
        assertThat(call(get("/api/prospects/export?columns=name"), manager, null).status()).isEqualTo(403);
        assertThat(call(get("/api/prospects/export?columns=name"), null, null).status()).isIn(401, 403);
    }
}
