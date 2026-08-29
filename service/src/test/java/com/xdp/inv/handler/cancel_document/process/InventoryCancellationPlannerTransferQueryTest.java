package com.xdp.inv.handler.cancel_document.process;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Contract chống tái xuất hiện lỗi gom cả SOURCE/TARGET vào inv_transaction site nguồn. */
class InventoryCancellationPlannerTransferQueryTest {

    @Test
    void transferCostIsGroupedFromEachLotSideAndExcludedFromNormalTransactionBranch()
            throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/com/xdp/inv/handler/cancel_document/process/InventoryCancellationPlanner.java"));

        assertThat(source)
                .contains("ih.transaction NOT IN ('TRN','TRANSFER')")
                .contains("ih.transaction IN ('TRN','TRANSFER')")
                .contains("UPPER(COALESCE(lt.ref_type,'')) IN ('SOURCE','TARGET')")
                .contains("s.site_id=lt.site_id")
                .contains("SUM(COALESCE(lt.quantity,0)")
                .doesNotContain("tx.base_unit")
                .doesNotContain("tx.base_quantity")
                .doesNotContain("s.site_id=tx.site_id\n+                     AND LOWER(s.unit)=LOWER(COALESCE(tx.base_unit,tx.unit))\n+                    LEFT JOIN (\n+                        SELECT company_id,inv_transaction_id,\n+                               SUM(COALESCE(quantity,0)\n+                                   * COALESCE(unit_cost_at_time,unit_cost,0)) actual_amount\n+                        FROM scm_inv_service.lot_transaction\n+                        GROUP BY company_id,inv_transaction_id");
    }
}
