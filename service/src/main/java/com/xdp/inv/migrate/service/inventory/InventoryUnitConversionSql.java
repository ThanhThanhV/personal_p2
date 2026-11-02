package com.xdp.inv.migrate.service.inventory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Khôi phục quy đổi chỉ trong truy vấn migrate; không sửa cấu hình hay snapshot chứng từ nguồn. */
public final class InventoryUnitConversionSql {

    private static final Pattern INITIAL_WITH = Pattern.compile("(?is)^(\\s*(?:/\\*.*?\\*/\\s*)*)WITH\\s+");

    private InventoryUnitConversionSql() {
    }

    public static String withEvidence(String sql) {
        String statement = sql.replace("scm_inv_service.item_exchange", "inventory_rebuild_exchange");
        Matcher matcher = INITIAL_WITH.matcher(statement);
        if (matcher.find()) {
            statement = matcher.replaceFirst("$1");
            return "WITH " + EVIDENCE + ",\n" + statement;
        }
        return "WITH " + EVIDENCE + "\n" + statement;
    }

    // Schema legacy có thể lưu lượng/rate float4/float8; chuẩn hóa numeric trước chia/SUM/UNION để ROUND(...,12)
    // dùng đúng overload và không để nhánh số thực kéo toàn bộ bằng chứng về double precision.
    // Chỉ cast trong SELECT, không ALTER dữ liệu nguồn; vẫn chặn quy đổi thiếu, mâu thuẫn hoặc không chính xác.
    // Giữ bằng chứng phục hồi tính một lần; cho phép đẩy điều kiện item/unit xuống bảng cấu hình có index.
    // Materialize toàn bộ exchange khiến các LATERAL quét lại mọi quy đổi của company cho từng movement.
    private static final String EVIDENCE = """
            inventory_unit_tx AS MATERIALIZED (
              SELECT t.id,t.company_id,t.inv_header_id,t.item_id,LOWER(TRIM(t.unit)) from_unit,
                     LOWER(TRIM(i.unit)) to_unit,t.quantity::numeric quantity,
                     t.base_unit,t.base_quantity::numeric base_quantity
              FROM scm_inv_service.inv_transaction t
              JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
              JOIN scm_inv_service.item i ON i.company_id=t.company_id AND i.id=t.item_id
              WHERE t.company_id=:companyId AND t.status<>0 AND h.status=1 AND t.quantity>0
                AND h.transaction NOT LIKE 'TRANSFER%' AND COALESCE(h.ref_type,'')<>'DOCUMENT-CANCEL'
                AND NULLIF(TRIM(t.unit),'') IS NOT NULL AND NULLIF(TRIM(i.unit),'') IS NOT NULL
                AND LOWER(TRIM(t.unit))<>LOWER(TRIM(i.unit))
            ), inventory_unit_evidence AS (
              SELECT t.id,t.company_id,t.item_id,t.from_unit,t.to_unit,t.quantity,
                     t.base_quantity base_quantity,'TRANSACTION_SNAPSHOT' evidence_source
              FROM inventory_unit_tx t
              WHERE LOWER(TRIM(t.base_unit))=t.to_unit AND t.base_quantity>0
              UNION ALL
              SELECT t.id,t.company_id,t.item_id,t.from_unit,t.to_unit,t.quantity,
                     SUM(l.quantity::numeric),'LOT_TRANSACTION'
              FROM inventory_unit_tx t JOIN scm_inv_service.lot_transaction l
                ON l.company_id=t.company_id AND l.inv_transaction_id=t.id AND l.inv_header_id=t.inv_header_id
                  AND l.item_id=t.item_id AND l.status<>0
              GROUP BY t.id,t.company_id,t.item_id,t.from_unit,t.to_unit,t.quantity
              HAVING BOOL_AND(COALESCE(LOWER(TRIM(l.unit))=t.to_unit AND l.quantity>0,FALSE))
              UNION ALL
              SELECT t.id,t.company_id,t.item_id,t.from_unit,t.to_unit,t.quantity,
                     SUM(l.quantity::numeric),'LOT_HISTORY'
              FROM inventory_unit_tx t JOIN scm_inv_service.lot_history l
                ON l.company_id=t.company_id AND l.inv_transaction_id=t.id AND l.inv_header_id=t.inv_header_id
                  AND l.item_id=t.item_id AND l.status=1 AND l.command IN ('INCREASE','DECREASE')
              GROUP BY t.id,t.company_id,t.item_id,t.from_unit,t.to_unit,t.quantity
              HAVING BOOL_AND(COALESCE(LOWER(TRIM(l.unit))=t.to_unit AND l.quantity>0,FALSE))
            ), inventory_unit_snapshots AS (
              SELECT t.id,t.base_quantity/NULLIF(t.quantity,0) rate,t.base_quantity,t.to_unit
              FROM inventory_unit_tx t WHERE LOWER(TRIM(t.base_unit))=t.to_unit AND t.base_quantity>0
                AND t.quantity*ROUND(t.base_quantity/t.quantity,12)=t.base_quantity
                AND NOT EXISTS (SELECT 1 FROM inventory_unit_evidence e
                  WHERE e.id=t.id AND e.base_quantity<>t.base_quantity)
            ), inventory_unit_recovered AS MATERIALIZED (
              SELECT company_id,item_id,from_unit,to_unit,MIN(base_quantity/quantity) rate,
                     COUNT(*) evidence_count,STRING_AGG(DISTINCT evidence_source,',') evidence_sources
              FROM inventory_unit_evidence
              GROUP BY company_id,item_id,from_unit,to_unit
              HAVING MIN(base_quantity/quantity)=MAX(base_quantity/quantity)
                AND BOOL_AND(quantity*ROUND(base_quantity/quantity,12)=base_quantity)
            ), inventory_rebuild_exchange AS NOT MATERIALIZED (
              SELECT id,company_id,item_id,from_unit,to_unit,rate::numeric rate,status,modified_date
              FROM scm_inv_service.item_exchange WHERE company_id=:companyId AND status=1 AND rate>0
              UNION ALL
              SELECT 0::bigint,r.company_id,r.item_id,r.from_unit,r.to_unit,r.rate,1,NULL::timestamptz
              FROM inventory_unit_recovered r
              WHERE NOT EXISTS (
                SELECT 1 FROM scm_inv_service.item_exchange e
                WHERE e.company_id=r.company_id AND e.item_id=r.item_id AND e.status=1 AND e.rate>0
                  AND ((LOWER(TRIM(e.from_unit))=r.from_unit AND LOWER(TRIM(e.to_unit))=r.to_unit)
                    OR (LOWER(TRIM(e.to_unit))=r.from_unit AND LOWER(TRIM(e.from_unit))=r.to_unit)))
            )
            """;
}
