package com.compact.crm.controller;

import com.compact.crm.entity.Lead;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.util.TableExport;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** In Progress export: A-Z by organisation (case-insensitive, blanks last, id tie-break) with a 1..N S. No. */
class OpportunityInProgressExportOrderTest {

    private static Opportunity opp(long id, String company) {
        Lead lead = company == null ? null : Lead.builder().companyName(company).build();
        return Opportunity.builder().id(id).lead(lead).build();
    }

    @Test
    void sortsCaseInsensitively_blanksLast_withStableIdTieBreak() {

        List<Opportunity> sorted = OpportunityController.sortByOrganisation(List.of(
                opp(1, "zeta"), opp(2, null), opp(3, "Alpha"), opp(4, "  "), opp(6, "beta"), opp(5, "beta"), opp(7, "Beta")));

        assertThat(sorted).extracting(Opportunity::getId).containsExactly(3L, 5L, 6L, 7L, 1L, 2L, 4L);
    }

    @Test
    void serialNumberFollowsTheFinalOrder_fromOne() {

        List<Opportunity> sorted = OpportunityController.sortByOrganisation(
                List.of(opp(1, "B"), opp(2, "A"), opp(3, "C")));

        List<TableExport.Column<Opportunity>> columns = OpportunityController.withSerialNumber(
                List.of(TableExport.Column.text("Company", o -> o.getLead().getCompanyName())), sorted);

        assertThat(columns).extracting(TableExport.Column::header).containsExactly("S. No.", "Company");
        assertThat(sorted.stream().map(o -> columns.get(0).value().apply(o))).containsExactly(1, 2, 3);
        assertThat(sorted).extracting(Opportunity::getId).containsExactly(2L, 1L, 3L);
    }
}
