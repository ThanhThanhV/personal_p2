package com.xdp.inv.repository;

import com.xdp.inv.dto.filter.InvHeaderFilter;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import static org.assertj.core.api.Assertions.assertThat;

class InvHeaderTransferReportQueryTest {

    @Test
    void unfilteredLegacyReportQueryRemainsAvailableAndTenantScopedUntilReportMigration() throws Exception {
        String sql = InvHeaderRepo.class.getMethod("loadTransfer", Long.class)
                .getAnnotation(Query.class).value();
        assertThat(sql).contains("ih.company_id = :companyId", "ih.status = 1",
                "ih.transaction = 'TRANSFER'");
    }

    @Test
    void filteredLegacyReportQuerySupportsBothTransferTypesWithoutTransactionLotCrossJoin() throws Exception {
        String sql = InvHeaderRepo.class.getMethod("loadTransferByFilter", InvHeaderFilter.class, String.class)
                .getAnnotation(Query.class).value();

        assertTransferContract(sql);
    }

    private void assertTransferContract(String sql) {
        assertThat(sql)
                .contains("ih.transaction = 'TRANSFER'")
                .contains("lt.inv_header_id = ih.id")
                .contains("it.id = lt.inv_transaction_id")
                .contains("it.company_id = lt.company_id")
                .contains("ih.company_id = :#{#filter.companyId}")
                .contains("JOIN md_items item ON item.id = lt.item_id")
                .contains("lt.company_id = ih.company_id")
                .contains("lt.status <> 0")
                .doesNotContain("lt.inv_header_id = ih.id\n                AND lt.company_id = ih.company_id\n                JOIN scm_inv_service.inv_transaction");
    }
}
