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
 * V24 (an Opportunity's own assigned employee) on a real PostgreSQL, from a V23
 * database holding existing data. Same gating and warning as
 * OpportunityDetailsMigrationPostgresTest: runs only when CRM_TEST_PG_URL is
 * set, and DROPS the public schema of that database.
 *
 * Every existing Opportunity gets exactly its Lead's current assignee
 * (NULL stays NULL), Leads are untouched, and re-running the script does not
 * overwrite a later reassignment.
 */
@EnabledIfEnvironmentVariable(named = "CRM_TEST_PG_URL", matches = ".+")
class OpportunityAssigneeMigrationPostgresTest {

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
    void v24_backfillsEachOpportunityFromItsLead_withoutTouchingLeads_andIsRepeatable() throws Exception {

        try (Connection c = dataSource().getConnection(); Statement st = c.createStatement()) {
            st.execute("DROP SCHEMA public CASCADE");
            st.execute("CREATE SCHEMA public");
            ScriptUtils.executeSqlScript(c, new ClassPathResource("pg-baseline-v1.sql"));
        }

        flyway("23").migrate();

        exec("INSERT INTO roles (id, name, role_rank) VALUES (990, 'MIG_ROLE', 10) ON CONFLICT DO NOTHING");
        exec("INSERT INTO employees (id, name, email, phone, password, role_id) VALUES "
                + "(900, 'Owner A', 'a@x.test', '9999900000', 'x', 990), "
                + "(901, 'Owner B', 'b@x.test', '9999900001', 'x', 990)");
        exec("INSERT INTO leads (id, company_name, contact_person, phone, email, assigned_employee_id) VALUES "
                + "(910, 'Lead A', 'Ravi', '9812345678', 'ravi@a.test', 900), "
                + "(911, 'Lead B', 'Asha', '9800000000', 'asha@b.test', 901), "
                + "(912, 'Lead none', 'Nobody', '9800000001', 'n@c.test', NULL)");
        exec("INSERT INTO opportunities (id, title, lead_id) VALUES "
                + "(920, 'Opp A', 910), (921, 'Opp B', 911), (922, 'Opp none', 912)");

        assertThat(flyway("24").migrate().migrationsExecuted).isEqualTo(1);

        assertThat(scalar("SELECT assigned_employee_id FROM opportunities WHERE id = 920")).isEqualTo("900");
        assertThat(scalar("SELECT assigned_employee_id FROM opportunities WHERE id = 921")).isEqualTo("901");
        assertThat(scalar("SELECT assigned_employee_id IS NULL FROM opportunities WHERE id = 922")).isEqualTo("t");
        assertThat(scalar("SELECT count(*) FROM opportunities")).isEqualTo("3");

        // Leads untouched
        assertThat(scalar("SELECT string_agg(coalesce(assigned_employee_id::text, '-'), ',' ORDER BY id) FROM leads WHERE id >= 910"))
                .isEqualTo("900,901,-");

        // an Admin reassignment after the migration is never overwritten by a re-run
        exec("UPDATE opportunities SET assigned_employee_id = 901 WHERE id = 920");

        try (Connection c = dataSource().getConnection()) {
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/migration/V24__opportunity_assigned_employee.sql"));
        }

        assertThat(scalar("SELECT assigned_employee_id FROM opportunities WHERE id = 920")).isEqualTo("901");
        assertThat(scalar("SELECT assigned_employee_id FROM leads WHERE id = 910")).isEqualTo("900");

        // deleting an employee leaves the Opportunity (assignee cleared), not an error
        exec("DELETE FROM opportunities WHERE id = 921");
        exec("DELETE FROM leads WHERE id = 911");
        exec("UPDATE leads SET assigned_employee_id = NULL WHERE assigned_employee_id = 901");
        exec("DELETE FROM employees WHERE id = 901");
        assertThat(scalar("SELECT assigned_employee_id IS NULL FROM opportunities WHERE id = 920")).isEqualTo("t");
    }
}
