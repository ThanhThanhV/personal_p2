package com.xdp.inv.migrate.service.inventory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Khôi phục quy đổi chỉ trong truy vấn migrate; không sửa cấu hình hay snapshot chứng từ nguồn. */
public final class InventoryUnitConversionSql {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern INITIAL_WITH = Pattern.compile("(?is)^(\\s*(?:/\\*.*?\\*/\\s*)*)WITH\\s+");

    private InventoryUnitConversionSql() {
    }

    public static String loadCatalog(NamedParameterJdbcTemplate jdbcTemplate,
            MdInventoryCatalog mdCatalog, RequestContext context) {
        return loadCatalog(jdbcTemplate, mdCatalog, context, true);
    }

    public static String loadCatalog(NamedParameterJdbcTemplate jdbcTemplate,
            MdInventoryCatalog mdCatalog, RequestContext context, boolean includeExchanges) {
        List<Long> ids = jdbcTemplate.queryForList("""
                /* inventory_migration_catalog_item_ids */
                SELECT DISTINCT item_id FROM (
                  SELECT item_id FROM scm_inv_service.inv_transaction WHERE company_id=:companyId
                  UNION SELECT item_id FROM scm_inv_service.lot_transaction WHERE company_id=:companyId
                  UNION SELECT item_id FROM scm_inv_service.item_site WHERE company_id=:companyId
                  UNION SELECT item_id FROM scm_inv_service.item_warehouse WHERE company_id=:companyId
                  UNION SELECT item_id FROM scm_inv_service.lot_master WHERE company_id=:companyId
                  UNION SELECT item_id FROM scm_inv_service.item_site_history WHERE company_id=:companyId
                  UNION SELECT item_id FROM scm_inv_service.item_warehouse_history WHERE company_id=:companyId
                  UNION SELECT item_id FROM scm_inv_service.lot_history WHERE company_id=:companyId
                ) source WHERE item_id>0 ORDER BY item_id
                """, Map.of("companyId", context.getCompanyId()), Long.class);
        if (ids.isEmpty()) {
            return "[]";
        }
        LinkedHashSet<Long> itemIds = new LinkedHashSet<>(ids);
        Map<Long, ItemDTO> items = includeExchanges ? mdCatalog.itemsWithExchangesByIds(context, itemIds)
                : mdCatalog.itemsByIds(context, itemIds);
        if (!items.keySet().containsAll(itemIds)) {
            itemIds.removeAll(items.keySet());
            throw InventoryRebuildProblems.failure(Map.of("company_id", context.getCompanyId()),
                    "item.validate.not_found", Map.of("itemIds", List.copyOf(itemIds)));
        }
        try {
            return JSON.writeValueAsString(mdCatalog.itemConfigurations(items.values()));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Không tạo được cấu hình MD cho migrate tồn kho.", failure);
        }
    }

    /** Giai đoạn 2: chỉ còn dùng cấu hình MD qua withCatalogEvidence.
    public static String withEvidence(String sql) {
        String statement = sql.replace("scm_inv_service.item_exchange", "inventory_rebuild_exchange");
        Matcher matcher = INITIAL_WITH.matcher(statement);
        if (matcher.find()) {
            statement = matcher.replaceFirst("$1");
            return "WITH " + EVIDENCE + ",\n" + statement;
        }
        return "WITH " + EVIDENCE + "\n" + statement;
    }
    */

    /** Quan hệ cấu hình chỉ sống trong statement; không đọc bảng danh mục hoặc tạo bảng/cache tại Kho. */
    public static String withCatalog(String sql) {
        return prepend(sql, CATALOG);
    }

    public static String withCatalogEvidence(String sql) {
        return prepend(sql.replace("md_item_exchanges", "inventory_rebuild_exchange"),
                CATALOG + ",\n" + EVIDENCE);
    }

    private static String prepend(String sql, String relations) {
        Matcher matcher = INITIAL_WITH.matcher(sql);
        if (matcher.find()) {
            return "WITH " + relations + ",\n" + matcher.replaceFirst("$1");
        }
        return "WITH " + relations + "\n" + sql;
    }

    private static final String CATALOG = """
            md_items AS NOT MATERIALIZED (
              SELECT CAST(:companyId AS bigint) company_id,item.*
              FROM jsonb_to_recordset(CAST(:mdItems AS jsonb)) AS item(
                id bigint,code text,name text,unit text,stock boolean,pricing_method text,standard_cost numeric,
                status integer,serial_required boolean,use_manual_lot boolean,expiry_managed boolean,
                expiry_calculation_method text,expiry_days integer,expiry_policy_version bigint,exchanges jsonb)
            ), md_item_exchanges AS NOT MATERIALIZED (
              SELECT i.company_id,i.id item_id,exchange.* FROM md_items i
              CROSS JOIN LATERAL jsonb_to_recordset(i.exchanges) AS exchange(
                id bigint,from_unit text,to_unit text,rate numeric,status integer,modified_date timestamptz)
            )
            """;

    // Schema legacy có thể lưu lượng/rate float4/float8; chuẩn hóa numeric trước chia/SUM/UNION để ROUND(...,12)
    // dùng đúng overload và không để nhánh số thực kéo toàn bộ bằng chứng về double precision.
    // Chỉ cast trong SELECT, không ALTER dữ liệu nguồn; vẫn chặn quy đổi thiếu, mâu thuẫn hoặc không chính xác.
    // Giữ bằng chứng phục hồi tính một lần; cho phép đẩy điều kiện item/unit xuống bảng cấu hình có index.
    // Materialize toàn bộ exchange khiến các LATERAL quét lại mọi quy đổi của company cho từng movement.
    /** Giai đoạn 2: bằng chứng quy đổi cũ, giữ để đối chiếu.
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
    */
    private static final String EVIDENCE = """
            inventory_unit_tx AS MATERIALIZED (
              SELECT t.id,t.company_id,t.inv_header_id,t.item_id,LOWER(TRIM(t.unit)) from_unit,
                     LOWER(TRIM(i.unit)) to_unit,t.quantity::numeric quantity,
                     t.base_unit,t.base_quantity::numeric base_quantity
              FROM scm_inv_service.inv_transaction t
              JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
              JOIN md_items i ON i.company_id=t.company_id AND i.id=t.item_id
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
              FROM md_item_exchanges WHERE company_id=:companyId AND status=1 AND rate>0
              UNION ALL
              SELECT 0::bigint,r.company_id,r.item_id,r.from_unit,r.to_unit,r.rate,1,NULL::timestamptz
              FROM inventory_unit_recovered r
              WHERE NOT EXISTS (
                SELECT 1 FROM md_item_exchanges e
                WHERE e.company_id=r.company_id AND e.item_id=r.item_id AND e.status=1 AND e.rate>0
                  AND ((LOWER(TRIM(e.from_unit))=r.from_unit AND LOWER(TRIM(e.to_unit))=r.to_unit)
                    OR (LOWER(TRIM(e.to_unit))=r.from_unit AND LOWER(TRIM(e.from_unit))=r.to_unit)))
            )
            """;

}
