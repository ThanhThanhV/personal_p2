package com.xdp.inv.handler.cancel_document;

import com.xdp.inv.handler.cancel_document.process.InventoryCancellationPlanner;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import static org.mockito.Mockito.mock;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Connection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Read-only audit of the V2 GR cancellation guards against persisted beta data. */
@EnabledIfEnvironmentVariable(named = "CANCEL_DOCUMENT_BETA_DB_TEST", matches = "true")
class CancelDocumentV2BetaSmokeTest {

    @Test
    void auditsGrCancellationEligibilityWithoutChangingBetaData() throws Exception {
        NamedParameterJdbcTemplate jdbc = jdbc();
        long companyId = Long.parseLong(System.getenv("AUDIT_CID"));
        Map<String, Object> params = Map.of("companyId", companyId);

        List<Map<String, Object>> usageByType = jdbc.queryForList("""
                SELECT COALESCE(h.transaction,'<NO_HEADER>') transaction_type,COUNT(*) usage_count
                FROM scm_inv_service.lot_transaction lt
                LEFT JOIN scm_inv_service.inv_header h
                  ON h.company_id=lt.company_id AND h.id=lt.inv_header_id
                WHERE lt.company_id=:companyId
                GROUP BY COALESCE(h.transaction,'<NO_HEADER>')
                ORDER BY usage_count DESC,transaction_type
                """, params);

        Map<String, Object> audit = jdbc.queryForMap("""
                WITH gr_lots AS (
                    SELECT DISTINCT h.id header_id,h.code header_code,lm.id lot_id,
                           lm.quantity,lm.available
                    FROM scm_inv_service.inv_header h
                    JOIN scm_inv_service.inv_transaction tx
                      ON tx.company_id=h.company_id AND tx.inv_header_id=h.id
                    JOIN scm_inv_service.lot_master lm
                      ON lm.company_id=tx.company_id AND lm.id=tx.lot_id
                    WHERE h.company_id=:companyId AND h.transaction='GR' AND h.status=1
                      AND COALESCE(h.canceled,FALSE)=FALSE
                ), classified AS (
                    SELECT g.*,
                           EXISTS(SELECT 1 FROM scm_inv_service.lot_transaction lt
                                  WHERE lt.company_id=:companyId AND lt.lot_id=g.lot_id) used,
                           (g.quantity IS NOT NULL AND g.available IS NOT NULL
                            AND g.available=g.quantity) untouched
                    FROM gr_lots g
                ), header_classified AS (
                    SELECT header_id,BOOL_AND(NOT used AND untouched) eligible
                    FROM classified GROUP BY header_id
                )
                SELECT COUNT(*) gr_lot_count,
                       COUNT(*) FILTER(WHERE used) used_lot_count,
                       COUNT(*) FILTER(WHERE NOT untouched) changed_balance_count,
                       COUNT(*) FILTER(WHERE NOT used AND untouched) eligible_lot_count,
                       COUNT(*) FILTER(WHERE quantity IS NULL OR available IS NULL) null_balance_count,
                       COUNT(*) FILTER(WHERE quantity<0 OR available<0) negative_balance_count,
                       COUNT(*) FILTER(WHERE available>quantity) over_available_count,
                       (SELECT COUNT(*) FROM header_classified) gr_header_count,
                       (SELECT COUNT(*) FROM header_classified WHERE eligible) eligible_header_count
                FROM classified
                """, params);

        List<Map<String, Object>> eligibleSamples = jdbc.queryForList("""
                SELECT h.code header_code,lm.code lot_code,lm.quantity,lm.available
                FROM scm_inv_service.inv_header h
                JOIN scm_inv_service.inv_transaction tx
                  ON tx.company_id=h.company_id AND tx.inv_header_id=h.id
                JOIN scm_inv_service.lot_master lm
                  ON lm.company_id=tx.company_id AND lm.id=tx.lot_id
                WHERE h.company_id=:companyId AND h.transaction='GR' AND h.status=1
                  AND COALESCE(h.canceled,FALSE)=FALSE
                  AND lm.quantity IS NOT NULL AND lm.available=lm.quantity
                  AND NOT EXISTS(
                      SELECT 1
                      FROM scm_inv_service.inv_transaction all_tx
                      JOIN scm_inv_service.lot_master all_lm
                        ON all_lm.company_id=all_tx.company_id AND all_lm.id=all_tx.lot_id
                      WHERE all_tx.company_id=h.company_id AND all_tx.inv_header_id=h.id
                        AND (all_lm.quantity IS NULL OR all_lm.available IS NULL
                             OR all_lm.available<>all_lm.quantity
                             OR EXISTS(SELECT 1 FROM scm_inv_service.lot_transaction lt
                                       WHERE lt.company_id=:companyId AND lt.lot_id=all_lm.id))
                  )
                ORDER BY h.trans_date DESC,h.id DESC
                LIMIT 10
                """, params);

        // Chạy đúng các bảng/cột và điều kiện lõi của CancellationDependencyRepo.
        // Đây là audit read-only để bắt lỗi SQL/schema trước khi deploy.
        Map<String, Object> giDownstreamAudit = jdbc.queryForMap("""
                WITH source_headers AS (
                    SELECT h.id,h.create_date
                    FROM scm_inv_service.inv_header h
                    WHERE h.company_id=:companyId AND h.transaction='GI' AND h.status=1
                ), source_item_sites AS (
                    SELECT DISTINCT source.id source_header_id,
                           source.create_date source_create_date,item_site.id item_site_id
                    FROM source_headers source
                    JOIN scm_inv_service.inv_transaction tx
                      ON tx.company_id=:companyId AND tx.inv_header_id=source.id
                    JOIN scm_inv_service.item_site item_site
                      ON item_site.company_id=tx.company_id AND item_site.item_id=tx.item_id
                     AND item_site.site_id=tx.site_id
                     AND LOWER(item_site.unit)=LOWER(tx.unit)
                )
                SELECT COUNT(DISTINCT blocking.id) blocking_document_count
                FROM source_item_sites source
                JOIN scm_inv_service.item_site_history history
                  ON history.company_id=:companyId AND history.item_site_id=source.item_site_id
                 AND history.status=1
                 AND (history.create_date>source.source_create_date
                      OR (history.create_date=source.source_create_date
                          AND history.inv_header_id>source.source_header_id))
                JOIN scm_inv_service.inv_header blocking
                  ON blocking.company_id=history.company_id AND blocking.id=history.inv_header_id
                WHERE blocking.status=1 AND COALESCE(blocking.canceled,FALSE)=FALSE
                  AND COALESCE(blocking.ref_type,'')<>'DOCUMENT-CANCEL'
                  AND blocking.transaction IN ('TRANSFER','ADJ-IN','ADJ-OUT')
                  AND blocking.id<>source.source_header_id
                """, params);

        // Gọi planner thật với một ID không tồn tại: toàn bộ native SQL vẫn được
        // PostgreSQL parse/execute nhưng không có master/history nào bị thay đổi.
        ItemSiteDTO probeSite = new ItemSiteDTO();
        probeSite.setId(Long.MIN_VALUE + 10L);
        DocumentResult probe = new DocumentResult();
        probe.setItemSites(List.of(probeSite));
        try (Connection connection = jdbc.getJdbcTemplate().getDataSource().getConnection()) {
            assertThat(new InventoryCancellationPlanner(mock(MdInventoryCatalog.class)).prepare(connection,
                    RequestContext.of(companyId, "cancel-document-read-only-audit"), probe))
                    .isNotNull();
        }

        assertThat(((Number) audit.get("gr_lot_count")).longValue()).isNotNegative();
        assertThat(((Number) audit.get("eligible_lot_count")).longValue()).isNotNegative();
        assertThat(((Number) giDownstreamAudit.get("blocking_document_count")).longValue())
                .isNotNegative();
        assertThat(eligibleSamples).allSatisfy(row ->
                assertThat(row.get("available").toString()).isEqualTo(row.get("quantity").toString()));

        System.out.println("CANCEL_DOCUMENT_V2_BETA_AUDIT=" + audit);
        System.out.println("CANCEL_DOCUMENT_V2_BETA_USAGE_BY_TYPE=" + usageByType);
        System.out.println("CANCEL_DOCUMENT_V2_BETA_ELIGIBLE_SAMPLES=" + eligibleSamples);
        System.out.println("CANCEL_DOCUMENT_V2_GI_DOWNSTREAM_AUDIT=" + giDownstreamAudit);
    }

    private NamedParameterJdbcTemplate jdbc() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                System.getenv("AUDIT_DB_URL"),
                System.getenv("AUDIT_DB_USER"),
                System.getenv("AUDIT_DB_PASSWORD"));
        dataSource.setDriverClassName("org.postgresql.Driver");
        return new NamedParameterJdbcTemplate(dataSource);
    }
}
