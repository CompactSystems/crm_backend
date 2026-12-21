package com.compact.crm.repository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V25 (an Opportunity's own AMC dates) on a real PostgreSQL, from a V24
 * database holding existing data. Same gating and warning as
 * OpportunityAssigneeMigrationPostgresTest: runs only when CRM_TEST_PG_URL is
 * set, and DROPS the public schema of that database.
 *
 * Every existing Opportunity gets exactly its Lead's current AMC dates (NULL
 * stays NULL), Leads are untouched, and re-running the script never overwrites
 * dates that were corrected on the Opportunity.
 */
@EnabledIfEnvironmentVariable(named = "CRM_TEST_PG_URL", matches = ".+")
class OpportunityAmcMigrationPostgresTest {

    private static final String URL = System.getenv("CRM_TEST_PG_URL");
    private static final String USER = System.getenv().getOrDefault("CRM_TEST_PG_USER", "postgres");
    private static final String PASSWORD = System.getenv().getOrDefault("CRM_TEST_PG_PASSWORD", "");

    private DriverManagerDataSource dataSource() {
        return new DriverManagerDataSource(URL, USER, PASSWORD);
    }

    private void exec(String sql) throws SQLException {
        try (Connection c = dataSource().getConnection(); Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private String scalar(String sql) throws SQLException {
        try (Connection c = dataSource().getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(dataSource())
                .locations("classpath:db/migration")
                .baselineVersion("1")
                .baselineOnMigrate(true)
                .target(target)
                .load();
    }

    @Test
    void v25_copiesTheLeadDatesToEachOpportunity_withoutTouchingLeads_andIsRepeatable() throws Exception {

        try (Connection c = dataSource().getConnection(); Statement st = c.createStatement()) {
            st.execute("DROP SCHEMA public CASCADE");
            st.execute("CREATE SCHEMA public");
            ScriptUtils.executeSqlScript(c, new ClassPathResource("pg-baseline-v1.sql"));
        }

        flyway("24").migrate();

        exec("INSERT INTO leads (id, company_name, contact_person, phone, email, amc_from_date, amc_to_date) VALUES "
                + "(910, 'Lead both', 'Ravi', '9812345678', 'ravi@a.test', DATE '2026-04-01', DATE '2027-03-31'), "
                + "(911, 'Lead from only', 'Asha', '9800000000', 'asha@b.test', DATE '2026-05-01', NULL), "
                + "(912, 'Lead none', 'Nobody', '9800000001', 'n@c.test', NULL, NULL)");
        exec("INSERT INTO opportunities (id, title, lead_id) VALUES "
                + "(920, 'Opp both', 910), (921, 'Opp from only', 911), (922, 'Opp none', 912), (923, 'Opp no lead', NULL)");

        assertThat(flyway("25").migrate().migrationsExecuted).isEqualTo(1);

        assertThat(scalar("SELECT amc_from_date || ' ' || amc_to_date FROM opportunities WHERE id = 920"))
                .isEqualTo("2026-04-01 2027-03-31");
        assertThat(scalar("SELECT amc_from_date::text FROM opportunities WHERE id = 921")).isEqualTo("2026-05-01");
        assertThat(scalar("SELECT amc_to_date IS NULL FROM opportunities WHERE id = 921")).isEqualTo("t");
        assertThat(scalar("SELECT (amc_from_date IS NULL AND amc_to_date IS NULL) FROM opportunities WHERE id = 922"))
                .isEqualTo("t");
        assertThat(scalar("SELECT (amc_from_date IS NULL AND amc_to_date IS NULL) FROM opportunities WHERE id = 923"))
                .isEqualTo("t");
        assertThat(scalar("SELECT count(*) FROM opportunities")).isEqualTo("4");

        // Leads untouched
        assertThat(scalar("SELECT string_agg(coalesce(amc_from_date::text, '-') || '/' || coalesce(amc_to_date::text, '-'), ',' ORDER BY id) "
                + "FROM leads WHERE id >= 910"))
                .isEqualTo("2026-04-01/2027-03-31,2026-05-01/-,-/-");

        // a correction made on the Opportunity is never overwritten by a re-run
        exec("UPDATE opportunities SET amc_from_date = DATE '2030-01-01', amc_to_date = DATE '2030-12-31' WHERE id = 920");

        try (Connection c = dataSource().getConnection()) {
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/migration/V25__opportunity_amc_dates.sql"));
        }

        assertThat(scalar("SELECT amc_from_date || ' ' || amc_to_date FROM opportunities WHERE id = 920"))
                .isEqualTo("2030-01-01 2030-12-31");
        assertThat(scalar("SELECT amc_from_date::text FROM leads WHERE id = 910")).isEqualTo("2026-04-01");
    }
}
