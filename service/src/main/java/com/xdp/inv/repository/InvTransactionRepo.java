package com.xdp.inv.repository;

import com.xdp.inv.dto.PeriodicCostTransaction;
import com.xdp.inv.dto.projection.ActualReceiptQtyProjection;
import com.xdp.inv.dto.projection.InventoryDocumentViolation;
import com.xdp.inv.dto.projection.GiDoIssueLine;
import com.xdp.inv.dto.projection.GiDoDraftReference;
import com.xdp.inv.dto.projection.GiDoUsageSummary;
import com.xdp.inv.dto.projection.InvReceiptDetailProjection;
import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.stock.HistoricalStockSql;
import com.xdp.inv.wms.operation.dto.WmsPutAwaySourceLineDTO;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.QuantitySummaryResponse;
import com.xdp.scm_inv.sdk.dto.response.RefUsageProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Repository
public interface InvTransactionRepo extends BaseRepo<InvTransaction, Long> {

    /**
     * Đối soát ảnh cuối của cả batch chứng từ sau flush: trùng hàng/kho/vị trí và thiếu tồn cấp giá.
     * SELECT chỉ đọc, dùng transaction caller, không tính lại giá hoặc ghi tồn; giới hạn theo header đầu vào.
     */
    /**
    @Query(value = """
            WITH requested AS (
              -- Metadata chỉ chứa các phiếu đang lưu/import/gửi duyệt; check_stock do trạng thái/loại phiếu quyết định.
              SELECT * FROM jsonb_to_recordset(CAST(:documents AS jsonb)) AS r(
                id bigint,code text,transaction text,check_stock boolean,check_duplicates boolean)
            ), lines AS (
              -- Dùng dòng hàng chính, không đếm các lô phân bổ của cùng một dòng thành hàng trùng.
              -- Legacy chỉ có lot_transaction mới dùng nhánh sau; điều chuyển chỉ lấy chiều SOURCE.
              SELECT r.*,t.item_id,t.site_id,t.warehouse_id,NULLIF(t.location_id,0) location_id,
                     t.quantity,t.unit,t.base_quantity,t.base_unit,
                     ((t.ref_id IS NOT NULL AND t.ref_id>0) OR NULLIF(BTRIM(t.ref_code),'') IS NOT NULL
                      OR NULLIF(BTRIM(t.ref_header_code),'') IS NOT NULL) has_ref
              FROM requested r JOIN {h-schema}inv_transaction t
                ON t.company_id=:companyId AND t.inv_header_id=r.id AND t.status<>0
              UNION ALL
              SELECT r.*,l.item_id,l.site_id,l.warehouse_id,NULLIF(l.location_id,0),l.quantity,l.unit,
                     NULL::numeric,NULL::text,
                     ((l.ref_id IS NOT NULL AND l.ref_id>0) OR NULLIF(BTRIM(l.ref_header_code),'') IS NOT NULL) has_ref
              FROM requested r JOIN {h-schema}lot_transaction l
                ON l.company_id=:companyId AND l.inv_header_id=r.id AND l.status<>0
              WHERE NOT EXISTS (SELECT 1 FROM {h-schema}inv_transaction t
                WHERE t.company_id=:companyId AND t.inv_header_id=r.id AND t.status<>0)
                AND (r.transaction NOT IN ('TRANSFER','INV-TRN','TRN') OR UPPER(l.ref_type)='SOURCE')
            ), duplicates AS (
              -- Cấp kho (location NULL/0) là một nhóm riêng; chỉ kiểm trùng các dòng tạo trực tiếp (không có tham chiếu).
              SELECT id,MIN(code) code,item_id,site_id,warehouse_id,location_id
              FROM lines WHERE COALESCE(check_duplicates,true) AND NOT has_ref
              GROUP BY id,item_id,site_id,warehouse_id,location_id HAVING COUNT(*)>1
            ), exchanges AS (
              -- Đọc quy đổi một lần cho toàn batch; chỉ cần cho các dòng thực sự phải kiểm tồn hiện tại.
              SELECT DISTINCT ON (e.item_id,LOWER(e.from_unit),LOWER(e.to_unit))
                     e.item_id,LOWER(e.from_unit) from_unit,LOWER(e.to_unit) to_unit,e.rate
              FROM {h-schema}item_exchange e
              WHERE e.company_id=:companyId AND e.status=1 AND e.rate>0
                AND e.item_id IN (SELECT item_id FROM lines WHERE check_stock)
              ORDER BY e.item_id,LOWER(e.from_unit),LOWER(e.to_unit),e.modified_date DESC NULLS LAST,e.id DESC
            ), demand AS (
              -- Quy nhu cầu về đơn vị gốc: COMPANY cộng ở site=0, SITE giữ đúng nhà máy của dòng.
              SELECT l.code,l.item_id,CASE WHEN :company THEN 0 ELSE l.site_id END site_id,
                     i.unit,i.code item_code,i.name item_name,
                     -- Snapshot đầy đủ nhưng sai lượng phải chặn, không tính nhu cầu thành 0
                     -- hoặc fallback sang lượng khác để hợp thức hóa phiếu. ADJ chỉ sửa giá vẫn cho 0/0.
                     CASE WHEN l.quantity IS NULL OR l.quantity<0 THEN NULL
                          WHEN LOWER(l.base_unit)=LOWER(i.unit) AND l.base_quantity IS NOT NULL THEN
                            CASE WHEN (l.quantity>0 AND l.base_quantity>0)
                                      OR (l.quantity=0 AND l.base_quantity=0) THEN l.base_quantity END
                          WHEN LOWER(l.unit)=LOWER(i.unit) THEN l.quantity
                          WHEN direct.rate>0 THEN l.quantity*direct.rate
                          WHEN reverse.rate>0 THEN l.quantity/reverse.rate END quantity
              -- LEFT JOIN để không làm mất nhu cầu khi master hàng thiếu hoặc nằm ở công ty khác.
              -- Khi đó quantity không quy đổi được, được gom thành lỗi nguồn thay vì âm thầm bỏ qua dòng.
              FROM lines l LEFT JOIN {h-schema}item i ON i.company_id=:companyId AND i.id=l.item_id
              LEFT JOIN exchanges direct ON direct.item_id=l.item_id
                AND direct.from_unit=LOWER(l.unit) AND direct.to_unit=LOWER(i.unit)
              LEFT JOIN exchanges reverse ON reverse.item_id=l.item_id
                AND reverse.from_unit=LOWER(i.unit) AND reverse.to_unit=LOWER(l.unit)
              WHERE l.check_stock AND COALESCE(i.stock,true)
            ), totals AS (
              -- Cộng cả những dòng khác kho/vị trí và khác phiếu trong batch nhưng cùng tồn cấp giá.
              SELECT item_id,site_id,MIN(unit) unit,MIN(item_code) item_code,MIN(item_name) item_name,
                     STRING_AGG(DISTINCT code,', ' ORDER BY code) code,SUM(quantity) required,
                     BOOL_OR(quantity IS NULL OR quantity<0) invalid
              FROM demand GROUP BY item_id,site_id
            ), failures AS (
              -- Trả nguyên nhân để validator đổi sang thông báo i18n; chỉ đọc available, không trừ tồn tại đây.
              SELECT 'DUPLICATE' reason,d.code,d.item_id,d.site_id,d.warehouse_id,d.location_id,
                     i.code item_code,i.name item_name,i.unit,NULL::numeric required,NULL::numeric available
              FROM duplicates d LEFT JOIN {h-schema}item i ON i.company_id=:companyId AND i.id=d.item_id
              UNION ALL
              SELECT CASE WHEN t.invalid OR (s.id IS NOT NULL AND (s.available IS NULL
                              OR LOWER(s.unit) IS DISTINCT FROM LOWER(t.unit))) THEN 'SOURCE' ELSE 'STOCK' END,
                     t.code,t.item_id,t.site_id,NULL::bigint,NULL::bigint,t.item_code,t.item_name,t.unit,
                     t.required,COALESCE(s.available,0)
              FROM totals t LEFT JOIN {h-schema}item_site s
                ON s.company_id=:companyId AND s.item_id=t.item_id AND s.site_id=t.site_id
              WHERE t.invalid OR s.available IS NULL OR LOWER(s.unit) IS DISTINCT FROM LOWER(t.unit)
                OR t.required>s.available
            )
            SELECT f.reason,f.code,f.item_code AS "itemCode",f.item_name AS "itemName",f.unit,f.required,f.available,
                   s.code AS "siteCode",w.code AS "warehouseCode",p.code AS "locationCode"
            FROM failures f LEFT JOIN {h-schema}site s ON s.company_id=:companyId AND s.id=f.site_id
            LEFT JOIN {h-schema}warehouse w ON w.company_id=:companyId AND w.id=f.warehouse_id
            LEFT JOIN {h-schema}warehouse_location p ON p.company_id=:companyId AND p.id=f.location_id
            ORDER BY CASE f.reason WHEN 'DUPLICATE' THEN 0 WHEN 'SOURCE' THEN 1 ELSE 2 END,
                     f.code,f.item_code,f.site_id,f.warehouse_id,f.location_id LIMIT 1
            """, nativeQuery = true)
    Optional<InventoryDocumentViolation> findInventoryDocumentViolation(
            @Param("companyId") Long companyId, @Param("company") boolean company,
            @Param("documents") String documents);
    */

    @Query(value = """
            SELECT t.item_id
            FROM {h-schema}inv_transaction t
            WHERE t.company_id = :companyId
              AND t.inv_header_id IN (:headerIds)
              AND t.status <> 0
              AND t.item_id IS NOT NULL
            UNION
            SELECT l.item_id
            FROM {h-schema}lot_transaction l
            WHERE l.company_id = :companyId
              AND l.inv_header_id IN (:headerIds)
              AND l.status <> 0
              AND l.item_id IS NOT NULL
            """, nativeQuery = true)
    Set<Long> findInventoryDocumentItemIds(@Param("companyId") Long companyId, @Param("headerIds") Set<Long> headerIds);

    @Query(value = HistoricalStockSql.CATALOG_INPUT + """
            requested AS (
              -- Metadata chỉ chứa các phiếu đang lưu/import/gửi duyệt; check_stock do trạng thái/loại phiếu quyết định.
              SELECT * FROM jsonb_to_recordset(CAST(:documents AS jsonb)) AS r(
                id bigint,code text,transaction text,check_stock boolean,check_duplicates boolean)
            ), lines AS (
              -- Dùng dòng hàng chính, không đếm các lô phân bổ của cùng một dòng thành hàng trùng.
              -- Legacy chỉ có lot_transaction mới dùng nhánh sau; điều chuyển chỉ lấy chiều SOURCE.
              SELECT r.*,t.item_id,t.site_id,t.warehouse_id,NULLIF(t.location_id,0) location_id,
                     t.quantity,t.unit,t.base_quantity,t.base_unit,
                     ((t.ref_id IS NOT NULL AND t.ref_id>0) OR NULLIF(BTRIM(t.ref_code),'') IS NOT NULL
                      OR NULLIF(BTRIM(t.ref_header_code),'') IS NOT NULL) has_ref
              FROM requested r JOIN {h-schema}inv_transaction t
                ON t.company_id=:companyId AND t.inv_header_id=r.id AND t.status<>0
                      AND COALESCE(t.is_discount_item, false) = false
              UNION ALL
              SELECT r.*,l.item_id,l.site_id,l.warehouse_id,NULLIF(l.location_id,0),l.quantity,l.unit,
                     NULL::numeric,NULL::text,
                     ((l.ref_id IS NOT NULL AND l.ref_id>0) OR NULLIF(BTRIM(l.ref_header_code),'') IS NOT NULL) has_ref
              FROM requested r JOIN {h-schema}lot_transaction l
                ON l.company_id=:companyId AND l.inv_header_id=r.id AND l.status<>0
              WHERE NOT EXISTS (SELECT 1 FROM {h-schema}inv_transaction t
                WHERE t.company_id=:companyId AND t.inv_header_id=r.id AND t.status<>0)
                AND (r.transaction NOT IN ('TRANSFER','INV-TRN','TRN') OR UPPER(l.ref_type)='SOURCE')
            ), duplicates AS (
              -- Cấp kho (location NULL/0) là một nhóm riêng; chỉ kiểm trùng các dòng tạo trực tiếp (không có tham chiếu).
              SELECT id,MIN(code) code,item_id,site_id,warehouse_id,location_id
              FROM lines WHERE COALESCE(check_duplicates,true) AND NOT has_ref
              GROUP BY id,item_id,site_id,warehouse_id,location_id HAVING COUNT(*)>1
            ), exchanges AS (
              -- Đọc quy đổi một lần cho toàn batch; chỉ cần cho các dòng thực sự phải kiểm tồn hiện tại.
              SELECT DISTINCT ON (e.item_id,LOWER(e.from_unit),LOWER(e.to_unit))
                     e.item_id,LOWER(e.from_unit) from_unit,LOWER(e.to_unit) to_unit,e.rate
              FROM md_exchanges e
              WHERE e.status=1 AND e.rate>0
                AND e.item_id IN (SELECT item_id FROM lines WHERE check_stock)
              ORDER BY e.item_id,LOWER(e.from_unit),LOWER(e.to_unit),e.modified_date DESC NULLS LAST,e.id DESC
            ), demand AS (
              -- Quy nhu cầu về đơn vị gốc: COMPANY cộng ở site=0, SITE giữ đúng nhà máy của dòng.
              SELECT l.code,l.item_id,CASE WHEN :company THEN 0 ELSE l.site_id END site_id,
                     i.unit,i.code item_code,i.name item_name,
                     -- Snapshot đầy đủ nhưng sai lượng phải chặn, không tính nhu cầu thành 0
                     -- hoặc fallback sang lượng khác để hợp thức hóa phiếu. ADJ chỉ sửa giá vẫn cho 0/0.
                     CASE WHEN l.quantity IS NULL OR l.quantity<0 THEN NULL
                          WHEN LOWER(l.base_unit)=LOWER(i.unit) AND l.base_quantity IS NOT NULL THEN
                            CASE WHEN (l.quantity>0 AND l.base_quantity>0)
                                      OR (l.quantity=0 AND l.base_quantity=0) THEN l.base_quantity END
                          WHEN LOWER(l.unit)=LOWER(i.unit) THEN l.quantity
                          WHEN direct.rate>0 THEN l.quantity*direct.rate
                          WHEN reverse.rate>0 THEN l.quantity/reverse.rate END quantity
              -- LEFT JOIN để không làm mất nhu cầu khi master hàng thiếu hoặc nằm ở công ty khác.
              -- Khi đó quantity không quy đổi được, được gom thành lỗi nguồn thay vì âm thầm bỏ qua dòng.
              FROM lines l LEFT JOIN md_items i ON i.id=l.item_id
              LEFT JOIN exchanges direct ON direct.item_id=l.item_id
                AND direct.from_unit=LOWER(l.unit) AND direct.to_unit=LOWER(i.unit)
              LEFT JOIN exchanges reverse ON reverse.item_id=l.item_id
                AND reverse.from_unit=LOWER(i.unit) AND reverse.to_unit=LOWER(l.unit)
              WHERE l.check_stock AND COALESCE(i.stock,true)
            ), totals AS (
              -- Cộng cả những dòng khác kho/vị trí và khác phiếu trong batch nhưng cùng tồn cấp giá.
              SELECT item_id,site_id,MIN(unit) unit,MIN(item_code) item_code,MIN(item_name) item_name,
                     STRING_AGG(DISTINCT code,', ' ORDER BY code) code,SUM(quantity) required,
                     BOOL_OR(quantity IS NULL OR quantity<0) invalid
              FROM demand GROUP BY item_id,site_id
            ), failures AS (
              -- Trả nguyên nhân để validator đổi sang thông báo i18n; chỉ đọc available, không trừ tồn tại đây.
              SELECT 'DUPLICATE' reason,d.code,d.item_id,d.site_id,d.warehouse_id,d.location_id,
                     i.code item_code,i.name item_name,i.unit,NULL::numeric required,NULL::numeric available
              FROM duplicates d LEFT JOIN md_items i ON i.id=d.item_id
              UNION ALL
              SELECT CASE WHEN t.invalid OR (s.id IS NOT NULL AND (s.available IS NULL
                              OR LOWER(s.unit) IS DISTINCT FROM LOWER(t.unit))) THEN 'SOURCE' ELSE 'STOCK' END,
                     t.code,t.item_id,t.site_id,NULL::bigint,NULL::bigint,t.item_code,t.item_name,t.unit,
                     t.required,COALESCE(s.available,0)
              FROM totals t LEFT JOIN {h-schema}item_site s
                ON s.company_id=:companyId AND s.item_id=t.item_id AND s.site_id=t.site_id
              WHERE t.invalid OR s.available IS NULL OR LOWER(s.unit) IS DISTINCT FROM LOWER(t.unit)
                OR t.required>s.available
            )
            SELECT f.reason,f.code,f.item_code AS "itemCode",f.item_name AS "itemName",f.unit,f.required,f.available,
                   f.site_id AS "siteId", f.warehouse_id AS "warehouseId", f.location_id AS "locationId"
            FROM failures f
            ORDER BY CASE f.reason WHEN 'DUPLICATE' THEN 0 WHEN 'SOURCE' THEN 1 ELSE 2 END,
                     f.code,f.item_code,f.site_id,f.warehouse_id,f.location_id LIMIT 1
            """, nativeQuery = true)
    Optional<InventoryDocumentViolation> findInventoryDocumentViolation(
            @Param("companyId") Long companyId, @Param("company") boolean company,
            @Param("documents") String documents,
            @Param("catalog") String catalog);

    /** Chỉ đọc chi tiết, không JOIN header: lưu phiếu mới có thể chưa INSERT header trong cùng transaction. */
    @Query("""
            SELECT NEW com.xdp.inv.dto.projection.GiDoIssueLine(
                t.id, t.itemId, t.siteId, t.warehouseId, t.locationId,
                t.refId, t.refCode, t.refHeaderCode, t.unit, t.quantity)
            FROM InvTransaction t
            WHERE t.companyId = :cid AND t.invHeaderId = :headerId AND t.status <> 0
              AND (t.refType = 'DO' OR (t.refType IS NULL AND (t.refId IS NOT NULL OR t.refCode IS NOT NULL)))
            ORDER BY t.id
            """)
    Stream<GiDoIssueLine> streamGiDoLines(@Param("cid") Long cid, @Param("headerId") Long headerId);

    @Query("""
            SELECT (COUNT(t) > 0)
            FROM InvTransaction t
            WHERE t.companyId = :companyId
              AND t.invHeaderId = :headerId
              AND t.refType = :refType
              AND (t.status IS NULL OR t.status <> 0)
            """)
    boolean existsByCompanyIdAndInvHeaderIdAndRefType(
            @Param("companyId") Long companyId,
            @Param("headerId") Long headerId,
            @Param("refType") String refType
    );

    /** Tổng GI khác đã kéo DO: nháp/chờ/đã duyệt, loại phiếu hiện tại và phiếu đã đảo hợp lệ. */
    @Query("""
            SELECT NEW com.xdp.inv.dto.projection.GiDoUsageSummary(
                t.refId, t.refCode, SUM(COALESCE(t.baseQuantity, t.quantity)))
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            WHERE t.companyId = :cid AND h.id <> :headerId
              AND (t.refId IN :refIds OR t.refCode IN :refCodes)
              AND (t.refType = 'DO' OR h.transType = 'GI-SO') AND h.status IN (1, 2, 5) AND t.status <> 0
              AND (h.refType IS NULL OR h.refType <> 'DOCUMENT-CANCEL')
              AND NOT EXISTS (SELECT c.id FROM InvHeader c
                  WHERE c.companyId = h.companyId AND c.refCode = h.code
                    AND c.refType = 'DOCUMENT-CANCEL' AND c.status = 1)
            GROUP BY t.refId, t.refCode
            """)
    Stream<GiDoUsageSummary> streamOtherGiDoUsage(@Param("cid") Long cid, @Param("headerId") Long headerId,
                                         @Param("refIds") Set<Long> refIds,
                                         @Param("refCodes") Set<String> refCodes);

    /** Gửi kèm nháp/pending tới SO để chốt lượng nguồn với ref_usage, vẫn giữ business key từng cặp DO–GI. */
    @Query("""
            SELECT NEW com.xdp.inv.dto.projection.GiDoDraftReference(
                t.id, h.code, t.refId, t.refHeaderCode, t.quantity, t.unit)
            FROM InvTransaction t JOIN InvHeader h ON h.companyId = t.companyId AND h.id = t.invHeaderId
            WHERE t.companyId = :cid AND h.id <> :headerId AND h.transType = 'GI-SO'
              AND h.status IN (2, 5) AND t.status <> 0 AND t.refId IN :refIds
              AND (h.refType IS NULL OR h.refType <> 'DOCUMENT-CANCEL')
            ORDER BY h.id, t.id
            """)
    Stream<GiDoDraftReference> streamOtherGiDoDrafts(@Param("cid") Long cid, @Param("headerId") Long headerId,
                                          @Param("refIds") Set<Long> refIds);

    @Query("""
            SELECT count(t) FROM InvTransaction t JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            WHERE t.companyId = :cid AND t.refHeaderCode IN :sources AND h.code NOT IN :receipts
              AND h.transType = :type AND h.status IN :statuses AND t.status <> 0
              AND (h.refType IS NULL OR h.refType <> :cancelType)
            """)
    long countOtherGrPoReferences(@Param("cid") Long cid, @Param("sources") Set<String> sources,
                                  @Param("receipts") Set<String> receipts, @Param("type") String type,
                                  @Param("statuses") Set<Integer> statuses, @Param("cancelType") String cancelType);

    /**
     * Gom usage cua nhieu audit detail trong mot query, khong lock DB.
     */
    @Query("""
            SELECT t.id AS id, d.id AS detailId, a.id AS auditId,
                   t.itemId AS itemId, l.code AS lotCode,
                   t.quantity AS quantity, t.unit AS unit, h.status AS status, h.code AS headerCode
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            LEFT JOIN InvAuditDetail d ON d.id = t.refId AND d.companyId = t.companyId
            JOIN InvAudit a ON a.companyId = t.companyId
                AND (a.id = d.auditId OR (d.id IS NULL AND (
                     (t.refType = 'AUDIT' AND t.refHeaderCode = a.code)
                     OR (t.refType IS NULL AND h.type = 'AUDIT'
                         AND (h.refCode = a.code OR t.refHeaderCode = a.code)))))
            LEFT JOIN LotMaster l ON l.id = t.lotId AND l.companyId = t.companyId
            WHERE t.companyId = :companyId AND a.id IN :auditIds
              AND (t.refType = 'AUDIT' OR (t.refType IS NULL AND h.type = 'AUDIT'))
              AND h.transaction IN ('ADJ-IN', 'ADJ-OUT')
              AND h.status IN (1, 2, 5, 6) AND h.id <> :excludeHeaderId
              AND (t.status IS NULL OR t.status <> 0)
              AND (h.refType IS NULL OR h.refType <> 'DOCUMENT-CANCEL')
            ORDER BY d.auditId, d.id, h.id, t.id
            """)
    List<AuditAdjustmentUsage> findAuditAdjustmentUsage(
            @Param("companyId") Long companyId,
            @Param("auditIds") Collection<Long> auditIds,
            @Param("excludeHeaderId") Long excludeHeaderId);

    interface AuditAdjustmentUsage {
        Long getId();

        Long getDetailId();

        Long getAuditId();

        Long getItemId();

        String getLotCode();

        BigDecimal getQuantity();

        String getUnit();

        Integer getStatus();

        String getHeaderCode();
    }

    /**
     * Đồng bộ lifecycle GR-PO theo đầu phiếu; không kích hoạt lại dòng đã disable.
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE InvTransaction line
            SET line.status = :status, line.modifiedDate = :modifiedDate,
                line.updateBy = :requester, line.version = COALESCE(line.version, 0) + 1
            WHERE line.companyId = :companyId AND line.invHeaderId = :headerId
              AND line.status IN (1, 2, 3, 4, 5, 6, 7, 8)
              AND line.status <> :status
              AND EXISTS (SELECT header.id FROM InvHeader header
                          WHERE header.companyId = :companyId AND header.id = :headerId
                            AND header.transaction = 'GR' AND header.transType = 'GR-PO'
                            AND header.status = :status
                            AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL'))
            """)
    int synchronizeGrPoStatus(@Param("companyId") Long companyId, @Param("headerId") Long headerId,
                              @Param("status") Integer status, @Param("modifiedDate") Instant modifiedDate,
                              @Param("requester") String requester);

    /** Giai đoạn 2: query danh mục cũ; hàm không còn caller chỉ giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.PrdMatIssueLineDTO(
                transaction.id, header.id, header.code, header.transType, header.status,
                header.transDate, header.documentDate,
                transaction.prdOrdId, transaction.prdOrdCode,
                transaction.itemId, item.code, item.name, transaction.quantity, transaction.unit,
                transaction.siteId, transaction.warehouseId, transaction.unitCost, transaction.totalAmount
            )
            FROM InvTransaction transaction
            JOIN InvHeader header
              ON header.id = transaction.invHeaderId
             AND header.companyId = transaction.companyId
            LEFT JOIN Item item
              ON item.id = transaction.itemId
             AND item.companyId = transaction.companyId
            WHERE transaction.companyId = :companyId
              AND header.transType IN ('GI-PROD', 'GI-MATERIAL')
              AND (header.status = 1 OR header.canceled = TRUE)
              AND transaction.prdOrdId IS NOT NULL
              AND header.transDate >= :fromDate
              AND header.transDate <= :toDate
              AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
              AND (:itemId IS NULL OR transaction.itemId = :itemId)
            ORDER BY header.transDate ASC, header.code ASC, transaction.id ASC
            """)
    List<PrdMatIssueLineDTO> findProductionMaterialIssueLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemId") Long itemId
    );
     */


    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.PrdMatCommitmentDTO(
                transaction.prdOrdId,
                transaction.itemId,
                SUM(CASE
                    WHEN header.transType = 'GI-MATERIAL' AND header.status IN (5, 2)
                     AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
                    THEN COALESCE(transaction.baseQuantity, transaction.quantity, 0)
                    ELSE 0
                END),
                SUM(COALESCE(transaction.baseQuantity, transaction.quantity, 0) * 0),
                SUM(CASE
                    WHEN header.transType = 'GR-MATERIAL' AND header.status IN (5, 2)
                     AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
                    THEN COALESCE(transaction.baseQuantity, transaction.quantity, 0)
                    ELSE 0
                END),
                SUM(COALESCE(transaction.baseQuantity, transaction.quantity, 0) * 0)
            )
            FROM InvTransaction transaction
            JOIN InvHeader header
              ON header.id = transaction.invHeaderId
             AND header.companyId = transaction.companyId
            WHERE transaction.companyId = :companyId
              AND header.transType IN ('GI-MATERIAL', 'GR-MATERIAL')
              AND header.status IN (5, 2)
              AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
              AND transaction.prdOrdId IN :prdOrdIds
              AND transaction.prdOrdId IS NOT NULL
              AND transaction.itemId IS NOT NULL
              AND (:excludeHeaderId IS NULL OR header.id <> :excludeHeaderId)
            GROUP BY transaction.prdOrdId, transaction.itemId
            """)
    List<PrdMatCommitmentDTO> sumProductionMaterialReservations(
            @Param("companyId") Long companyId,
            @Param("prdOrdIds") Collection<Long> prdOrdIds,
            @Param("excludeHeaderId") Long excludeHeaderId
    );

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.PrdProdCommitmentDTO(
                transaction.prdOrdId,
                transaction.itemId,
                SUM(CASE
                    WHEN header.transType = 'GR-PROD' AND header.status IN (5, 2)
                     AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
                    THEN COALESCE(transaction.baseQuantity, transaction.quantity, 0)
                    ELSE 0
                END),
                SUM(COALESCE(transaction.baseQuantity, transaction.quantity, 0) * 0)
            )
            FROM InvTransaction transaction
            JOIN InvHeader header
              ON header.id = transaction.invHeaderId
             AND header.companyId = transaction.companyId
            WHERE transaction.companyId = :companyId
              AND header.transType = 'GR-PROD'
              AND header.status IN (5, 2)
              AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
              AND transaction.prdOrdId IN :prdOrdIds
              AND transaction.prdOrdId IS NOT NULL
              AND transaction.itemId IS NOT NULL
              AND (:excludeHeaderId IS NULL OR header.id <> :excludeHeaderId)
            GROUP BY transaction.prdOrdId, transaction.itemId
            """)
    List<PrdProdCommitmentDTO> sumProductionProductReservations(
            @Param("companyId") Long companyId,
            @Param("prdOrdIds") Collection<Long> prdOrdIds,
            @Param("excludeHeaderId") Long excludeHeaderId
    );

    /** Giai đoạn 2: query danh mục cũ; hàm không còn caller chỉ giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.PrdProdReceiptLineDTO(
                transaction.id, header.id, header.code, header.transType, header.status,
                header.transDate, header.documentDate,
                transaction.prdOrdId, transaction.prdOrdCode,
                transaction.itemId, item.code, item.name,
                COALESCE(transaction.baseQuantity, transaction.quantity),
                COALESCE(transaction.unitBase, transaction.unit),
                transaction.siteId, transaction.warehouseId, transaction.unitCost
            )
            FROM InvTransaction transaction
            JOIN InvHeader header
              ON header.id = transaction.invHeaderId
             AND header.companyId = transaction.companyId
            LEFT JOIN Item item
              ON item.id = transaction.itemId
             AND item.companyId = transaction.companyId
            WHERE transaction.companyId = :companyId
              AND header.transType = 'GR-PROD'
              AND transaction.prdOrdId IS NOT NULL
              AND header.transDate >= :fromDate
              AND header.transDate <= :toDate
              AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
              AND (:itemId IS NULL OR transaction.itemId = :itemId)
            ORDER BY header.transDate ASC, header.code ASC, transaction.id ASC
            """)
    List<PrdProdReceiptLineDTO> findProductionProductReceiptLines(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemId") Long itemId
    );
     */


    @Query("""
            SELECT transaction.refId AS refId,
                   SUM(transaction.quantity) AS quantity
            FROM InvTransaction transaction
            JOIN InvHeader header ON header.id = transaction.invHeaderId
            WHERE transaction.companyId = :companyId
              AND transaction.refId IN :refIds
              AND header.companyId = :companyId
              AND header.transaction = :transactionType
              AND header.status IN :statuses
            GROUP BY transaction.refId
            """)
    Stream<ReferenceQuantityProjection> sumActiveQuantityByReferenceIds(
            @Param("companyId") Long companyId,
            @Param("refIds") Set<Long> refIds,
            @Param("transactionType") String transactionType,
            @Param("statuses") Set<Integer> statuses
    );

    Optional<InvTransaction> findByCompanyIdAndId(Long cid, Long id);

    List<InvTransaction> findAllByCompanyIdAndIdIn(Long cid, Collection<Long> ids);

    Stream<InvTransaction> streamAllByCompanyIdAndIdIn(Long cid, Collection<Long> ids);

    List<InvTransaction> findByCompanyIdAndRefCodeIn(Long companyId, Set<String> refCodes);

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("SELECT trans FROM InvTransaction trans JOIN Item item ON item.id = trans.itemId WHERE trans.companyId = :cid AND item.code = :itemCode")
    List<InvTransaction> findByCompanyIdAndItemCode(@Param("cid") Long cid, @Param("itemCode") String itemCode);
     */
    @Query("SELECT trans FROM InvTransaction trans WHERE trans.companyId = :cid AND trans.itemId IN :itemIds")
    List<InvTransaction> findByCatalogItemIds(@Param("cid") Long cid, @Param("itemIds") Set<Long> itemIds);

    List<InvTransaction> findByCompanyIdAndState(Long cid, String state);

    List<InvTransaction> findByCompanyIdAndInvHeaderIdIn(Long cid, Set<Long> invHeaderIds);

    List<InvTransaction> findByCompanyIdAndInvHeaderIdInAndPricingMethod(Long cid, Set<Long> invHeaderIds, String pricingMethod);

    Stream<InvTransaction> findByCompanyIdAndInvHeaderId(Long cid, Long invHeaderId);

    /**
    @Query("""
            SELECT transaction.id AS id,
                   header.id AS headerId,
                   header.code AS headerCode,
                   item.id AS itemId,
                   item.code AS itemCode,
                   item.name AS itemName,
                   site.id AS siteId,
                   site.code AS siteCode,
                   warehouse.id AS warehouseId,
                   warehouse.code AS warehouseCode,
                   location.id AS locationId,
                   location.code AS locationCode,
                   lot.id AS lotId,
                   lot.code AS lotCode,
                   transaction.quantity AS quantity,
                   transaction.unit AS unit
            FROM InvTransaction transaction
            JOIN InvHeader header ON header.id = transaction.invHeaderId
            JOIN Item item ON item.id = transaction.itemId
            JOIN Site site ON site.id = transaction.siteId
            JOIN Warehouse warehouse ON warehouse.id = transaction.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = transaction.locationId
            LEFT JOIN LotMaster lot ON lot.id = transaction.lotId
            WHERE transaction.companyId = :companyId
              AND header.companyId = :companyId
              AND transaction.invHeaderId IN :headerIds
              AND item.stock = TRUE
            ORDER BY transaction.createDate DESC
            """)
    Stream<PutAwaySourceLineProjection> findPutAwaySourceLinesByHeaderIds(
            @Param("companyId") Long companyId,
            @Param("headerIds") Set<Long> headerIds
    );
    */

    @Query("""
            SELECT NEW com.xdp.inv.wms.operation.dto.WmsPutAwaySourceLineDTO(
                transaction.id,
                header.id,
                header.code,
                transaction.itemId,
                transaction.siteId,
                transaction.warehouseId,
                transaction.locationId,
                lot.id,
                lot.code,
                transaction.quantity,
                transaction.unit
            )
            FROM InvTransaction transaction
            JOIN InvHeader header ON header.id = transaction.invHeaderId AND header.companyId = transaction.companyId
            LEFT JOIN LotMaster lot ON lot.id = transaction.lotId AND lot.companyId = transaction.companyId
            WHERE transaction.companyId = :companyId
              AND transaction.invHeaderId IN :headerIds
            ORDER BY transaction.createDate DESC
            """)
    Stream<WmsPutAwaySourceLineDTO> findPutAwaySourceLinesByHeaderIds(
            @Param("companyId") Long companyId,
            @Param("headerIds") Set<Long> headerIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("SELECT trans FROM InvTransaction trans JOIN Item item ON item.id = trans.itemId" +
            "    WHERE trans.companyId = :companyId " +
            "       AND (item.code LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR trans.status = :status) " +
            "    ORDER BY trans.createDate DESC ")
    Page<InvTransaction> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable);
     */
    @Query("SELECT trans FROM InvTransaction trans" +
            "    WHERE trans.companyId = :companyId " +
            "       AND (-1L IN :matchingItemIds OR trans.itemId IN :matchingItemIds) " +
            "       AND (-1 = :status OR trans.status = :status) " +
            "    ORDER BY trans.createDate DESC ")
    Page<InvTransaction> findByCompanyId(
            @Param("companyId") Long companyId,
            @Param("matchingItemIds") Set<Long> matchingItemIds,
            @Param("status") Integer status,
            Pageable pageable);

    @Query("SELECT i FROM InvTransaction i WHERE i.companyId = :companyId and i.code in :codes")
    Stream<InvTransaction> getByCodes(@Param("companyId") Long companyId, @Param("codes") Set<String> codes);

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT
                    trans.id AS id,
                    trans.manufacturedAt AS manufacturedAt, trans.expiredAt AS expiredAt,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.invHeaderId AS invHeaderId,
                    trans.itemId AS itemId,
                   i.name AS itemName,
                   i.code AS itemCode,
                   COALESCE(trans.pricingMethod, i.pricingMethod) AS itemPricingMethod,
                   COALESCE(i.serialRequired, false) AS itemSerialRequired,
                   COALESCE(i.serialSupplierRequired, false) AS itemSerialSupplierRequired,
                    trans.siteId AS siteId,
                    site.code AS siteCode,
                    trans.warehouseId AS warehouseId,
                    warehouse.code AS warehouseCode,
                    trans.locationId AS locationId,
                    location.code AS locationCode,
                   trans.lotId AS lotId,
                   lot.code AS lotCode,
                   COALESCE(trans.useManualLot, false) AS useManualLot,
                   trans.selectedLotCatalogId AS selectedLotCatalogId,
                   selectedCatalog.code AS selectedLotCatalogCode,
                    trans.locationPath AS locationPath,
                    trans.locationType AS locationType,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.costVarianceAmount AS costVarianceAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.itemPackagingId AS itemPackagingId,
                    trans.packagingCode AS packagingCode,
                    trans.packagingBarcode AS packagingBarcode,
                    trans.packagingSelectionSource AS packagingSelectionSource,
                    trans.description AS description
                FROM InvTransaction trans
                    INNER JOIN Item i ON i.id = trans.itemId
                    INNER JOIN Site site ON site.id = trans.siteId
                    INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                    LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
                    LEFT JOIN LotMaster lot ON lot.id = trans.lotId
                    LEFT JOIN LotCatalog selectedCatalog ON selectedCatalog.id = trans.selectedLotCatalogId
                        AND selectedCatalog.companyId = trans.companyId
                WHERE i.companyId = :companyId
                  AND trans.invHeaderId = :invHeaderId
                ORDER BY trans.createDate DESC
            """)
    Stream<ItemTransactionResponse> getByInvHeader(
            @Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId
    );
     */
    @Query("""
                SELECT
                    trans.id AS id,
                    trans.manufacturedAt AS manufacturedAt, trans.expiredAt AS expiredAt,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.invHeaderId AS invHeaderId,
                    trans.itemId AS itemId,
                   trans.pricingMethod AS itemPricingMethod,
                    trans.siteId AS siteId,
                    trans.warehouseId AS warehouseId,
                    trans.locationId AS locationId,
                   trans.lotId AS lotId,
                   lot.code AS lotCode,
                   COALESCE(trans.useManualLot, false) AS useManualLot,
                   trans.selectedLotCatalogId AS selectedLotCatalogId,
                   selectedCatalog.code AS selectedLotCatalogCode,
                    trans.locationPath AS locationPath,
                    trans.locationType AS locationType,
                    trans.quantity AS quantity,
                    trans.receiptOrderQuantity AS receiptOrderQuantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.itemPackagingId AS itemPackagingId,
                    trans.packagingCode AS packagingCode,
                    trans.packagingBarcode AS packagingBarcode,
                    trans.packagingSelectionSource AS packagingSelectionSource,
                    trans.description AS description
                FROM InvTransaction trans
                    LEFT JOIN LotMaster lot ON lot.id = trans.lotId
                    LEFT JOIN LotCatalog selectedCatalog ON selectedCatalog.id = trans.selectedLotCatalogId
                        AND selectedCatalog.companyId = trans.companyId
                WHERE trans.companyId = :companyId
                  AND trans.invHeaderId = :invHeaderId
                ORDER BY trans.createDate DESC
                """)
    Stream<ItemTransactionResponse> getByInvHeader(
            @Param("companyId") Long companyId,
            @Param("invHeaderId") Long invHeaderId
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("""
                SELECT
                    trans.id AS id,
                    trans.manufacturedAt AS manufacturedAt, trans.expiredAt AS expiredAt,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.refHeaderCode AS refHeaderCode,
                    trans.invHeaderId AS invHeaderId,
                    trans.itemId AS itemId,
                    i.name AS itemName,
                    i.code AS itemCode,
                    COALESCE(trans.pricingMethod, i.pricingMethod) AS itemPricingMethod,
                    COALESCE(i.serialRequired, false) AS itemSerialRequired,
                    COALESCE(i.serialSupplierRequired, false) AS itemSerialSupplierRequired,
                    trans.siteId AS siteId,
                    site.code AS siteCode,
                    trans.warehouseId AS warehouseId,
                    warehouse.code AS warehouseCode,
                    trans.locationId AS locationId,
                    location.code AS locationCode,
                    trans.lotId AS lotId,
                    lot.code AS lotCode,
                    COALESCE(trans.useManualLot, false) AS useManualLot,
                    trans.selectedLotCatalogId AS selectedLotCatalogId,
                    selectedCatalog.code AS selectedLotCatalogCode,
                    trans.locationPath AS locationPath,
                    trans.quantity AS quantity,
                    trans.totalAmount AS totalAmount,
                    trans.costVarianceAmount AS costVarianceAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.itemPackagingId AS itemPackagingId,
                    trans.packagingCode AS packagingCode,
                    trans.packagingBarcode AS packagingBarcode,
                    trans.packagingSelectionSource AS packagingSelectionSource,
                    trans.coaId AS coaId,
                    trans.sobId AS sobId,
                    trans.debit AS debit,
                    trans.credit AS credit,
                    trans.description AS description
                FROM InvTransaction trans
                INNER JOIN Item i ON i.id = trans.itemId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
                LEFT JOIN LotCatalog selectedCatalog ON selectedCatalog.id = trans.selectedLotCatalogId
                    AND selectedCatalog.companyId = trans.companyId
                WHERE i.companyId = :companyId
                  AND trans.invHeaderId IN :headerIds
                ORDER BY trans.createDate DESC
            """)
    Stream<ItemTransactionResponse> getByHeaders(
            @Param("companyId") Long companyId,
            @Param("headerIds") Set<Long> headerIds
    );
     */
    @Query("""
                SELECT
                    trans.id AS id,
                    trans.manufacturedAt AS manufacturedAt, trans.expiredAt AS expiredAt,
                    trans.refId AS refId,
                    trans.refCode AS refCode,
                    trans.refHeaderCode AS refHeaderCode,
                    trans.invHeaderId AS invHeaderId,
                    trans.itemId AS itemId,
                    trans.pricingMethod AS itemPricingMethod,
                    trans.siteId AS siteId,
                    trans.warehouseId AS warehouseId,
                    trans.locationId AS locationId,
                    trans.lotId AS lotId,
                    lot.code AS lotCode,
                    COALESCE(trans.useManualLot, false) AS useManualLot,
                    trans.selectedLotCatalogId AS selectedLotCatalogId,
                    selectedCatalog.code AS selectedLotCatalogCode,
                    trans.locationPath AS locationPath,
                    trans.quantity AS quantity,
                    trans.receiptOrderQuantity AS receiptOrderQuantity,
                    trans.totalAmount AS totalAmount,
                    trans.unitCost AS unitCost,
                    trans.unit AS unit,
                    trans.itemPackagingId AS itemPackagingId,
                    trans.packagingCode AS packagingCode,
                    trans.packagingBarcode AS packagingBarcode,
                    trans.packagingSelectionSource AS packagingSelectionSource,
                    trans.coaId AS coaId,
                    trans.sobId AS sobId,
                    trans.debit AS debit,
                    trans.credit AS credit,
                    trans.description AS description
                FROM InvTransaction trans
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
                LEFT JOIN LotCatalog selectedCatalog ON selectedCatalog.id = trans.selectedLotCatalogId
                    AND selectedCatalog.companyId = trans.companyId
                WHERE trans.companyId = :companyId
                  AND trans.invHeaderId IN :headerIds
                ORDER BY trans.createDate DESC
                """)
    Stream<ItemTransactionResponse> getByHeaders(
            @Param("companyId") Long companyId,
            @Param("headerIds") Set<Long> headerIds
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query(
            value = """
                        SELECT
                            trans.id AS id,
                            trans.manufactured_at AS manufacturedAt, trans.expired_at AS expiredAt,
                            trans.ref_id AS refId,
                            trans.ref_code AS refCode,
                            trans.ref_header_code AS refHeaderCode,
                            trans.inv_header_id AS invHeaderId,
                            trans.item_id AS itemId,
                            i.name AS itemName,
                            i.code AS itemCode,
                            i.unit AS baseUnit,
                            COALESCE(trans.pricing_method, i.pricing_method) AS itemPricingMethod,
                            COALESCE(i.lot_managed, FALSE) AS lotManaged,
                            COALESCE(i.serial_required, FALSE) AS itemSerialRequired,
                            COALESCE(i.serial_supplier_required, FALSE) AS itemSerialSupplierRequired,
                            trans.site_id AS siteId,
                            site.code AS siteCode,
                            trans.warehouse_id AS warehouseId,
                            warehouse.code AS warehouseCode,
                            trans.location_id AS locationId,
                            location.code AS locationCode,
                            trans.location_path AS locationPath,
                            trans.location_type AS locationType,
                            trans.lot_id AS lotId,
                            lm.code AS lotCode,
                            COALESCE(trans.use_manual_lot, FALSE) AS useManualLot,
                            trans.selected_lot_catalog_id AS selectedLotCatalogId,
                            selected_catalog.code AS selectedLotCatalogCode,
                            trans.coa_id AS coaId,
                            trans.sob_id AS sobId,
                            trans.debit AS debit,
                            trans.credit AS credit,
                            trans.quantity AS quantity,
                            trans.total_amount AS totalAmount,
                            trans.cost_variance_amount AS costVarianceAmount,
                            trans.adjust_diff_amount AS adjustDiffAmount,
                            trans.unit_cost AS unitCost,
                            trans.unit AS unit,
                            trans.item_packaging_id AS itemPackagingId,
                            trans.packaging_code AS packagingCode,
                            trans.packaging_barcode AS packagingBarcode,
                            trans.packaging_selection_source AS packagingSelectionSource,
                            trans.description AS description,
                            trans.create_by AS createBy,
                            trans.create_date AS createDate,
                            trans.modified_date AS modifiedDate,
                            trans.update_by AS updateBy,
                            COALESCE(iwh.available, 0) AS available,
                            ex_data.exchanges::text AS exchanges,
                            ex_data.info_exchanges::text AS infoExchanges,
                            jsonb_build_object(
                                'id', lm.id,
                                'quantity', lm.quantity,
                                'available', COALESCE(lm.available, 0),
                                'unitCost', lm.unit_cost
                            )::text AS lotInfo
                        FROM {h-schema}inv_transaction trans
                        INNER JOIN {h-schema}item i
                            ON i.company_id = trans.company_id
                           AND i.id = trans.item_id
                        INNER JOIN {h-schema}site site
                            ON site.company_id = trans.company_id
                           AND site.id = trans.site_id
                        INNER JOIN {h-schema}warehouse warehouse
                            ON warehouse.company_id = trans.company_id
                           AND warehouse.id = trans.warehouse_id
                        LEFT JOIN {h-schema}warehouse_location location
                            ON location.company_id = trans.company_id
                           AND location.id = trans.location_id

                        //
                         * Lấy đúng dòng tồn kho.
                         *
                         * Tồn cấp kho:
                         * - trans.location_id IS NULL
                         * - hoặc trans.location_id = trans.warehouse_id
                         *
                         * Dòng item_warehouse cấp kho:
                         * - iw.location_id IS NULL
                         * - hoặc iw.location_id = iw.warehouse_id
                         *
                         * Tồn theo vị trí:
                         * - trans.location_id <> trans.warehouse_id
                         * - iw.location_id = trans.location_id
                         //
                        LEFT JOIN LATERAL (
                            SELECT
                                iw.id,
                                iw.available,
                                iw.location_id
                            FROM {h-schema}item_warehouse iw
                            WHERE iw.company_id = trans.company_id
                              AND iw.item_id = trans.item_id
                              AND iw.site_id = trans.site_id
                              AND iw.warehouse_id = trans.warehouse_id
                              AND iw.status = 1
                              AND (
                                    (
                                        (
                                            trans.location_id IS NULL
                                            OR trans.location_id = trans.warehouse_id
                                        )
                                        AND
                                        (
                                            iw.location_id IS NULL
                                            OR iw.location_id = iw.warehouse_id
                                        )
                                    )
                                    OR
                                    (
                                        trans.location_id IS NOT NULL
                                        AND trans.location_id <> trans.warehouse_id
                                        AND iw.location_id = trans.location_id
                                    )
                              )
                            ORDER BY
                                CASE
                                    WHEN iw.location_id IS NOT DISTINCT FROM trans.location_id
                                        THEN 0
                                    WHEN iw.location_id = trans.warehouse_id
                                        THEN 1
                                    WHEN iw.location_id IS NULL
                                        THEN 2
                                    ELSE 3
                                END,
                                iw.modified_date DESC NULLS LAST,
                                iw.id DESC
                            LIMIT 1
                        ) iwh ON TRUE
                        LEFT JOIN {h-schema}lot_master lm
                            ON lm.company_id = trans.company_id
                           AND lm.id = trans.lot_id
                        LEFT JOIN {h-schema}lot_catalog selected_catalog
                            ON selected_catalog.company_id = trans.company_id
                           AND selected_catalog.id = trans.selected_lot_catalog_id

                        //
                         * Lấy danh sách đơn vị quy đổi và tồn khả dụng
                         * theo từng đơn vị.
                         *
                         * Quy ước:
                         * from_unit = đơn vị quy đổi
                         * to_unit   = đơn vị cơ sở
                         * rate      = số đơn vị cơ sở trong 1 from_unit
                         *
                         * Ví dụ:
                         * 1 THUNG = 24 CAI
                         * available THUNG = available CAI / 24
                         //
                        LEFT JOIN LATERAL (
                            SELECT
                                jsonb_agg(
                                    unit_data.unit
                                    ORDER BY unit_data.sort_order, unit_data.unit
                                ) AS exchanges,
                                jsonb_agg(
                                    jsonb_build_object(
                                        'unit', unit_data.unit,
                                        'rate', unit_data.rate,
                                        'available',
                                            COALESCE(iwh.available, 0)
                                            / NULLIF(unit_data.rate, 0)
                                    )
                                    ORDER BY unit_data.sort_order, unit_data.unit
                                ) AS info_exchanges
                            FROM (
                                //
                                 * Đơn vị cơ sở.
                                 //
                                SELECT
                                    i.unit::varchar AS unit,
                                    1::numeric AS rate,
                                    0 AS sort_order
                                UNION ALL

                                //
                                 * Các đơn vị quy đổi trực tiếp về đơn vị cơ sở.
                                 //
                                SELECT
                                    exchange_data.unit,
                                    exchange_data.rate,
                                    1 AS sort_order
                                FROM (
                                    SELECT DISTINCT ON (item_ex.from_unit)
                                        item_ex.from_unit::varchar AS unit,
                                        COALESCE(item_ex.rate, 1)::numeric AS rate
                                    FROM {h-schema}item_exchange item_ex
                                    WHERE item_ex.company_id = i.company_id
                                      AND item_ex.item_id = i.id
                                      AND item_ex.status = 1
                                      AND item_ex.from_unit IS NOT NULL
                                      AND item_ex.from_unit <> i.unit
                                      AND item_ex.to_unit = i.unit
                                    ORDER BY
                                        item_ex.from_unit,
                                        item_ex.modified_date DESC NULLS LAST,
                                        item_ex.id DESC
                                ) exchange_data
                            ) unit_data
                        ) ex_data ON TRUE
                        WHERE trans.company_id = :cid
                          AND trans.inv_header_id = :invHeaderId
                          AND (
                                :keyword = '#'
                                OR LOWER(
                                    CONCAT(
                                        COALESCE(i.code, ''),
                                        COALESCE(i.name, '')
                                    )
                                ) LIKE CONCAT(
                                    '%',
                                    LOWER(COALESCE(:keyword, '')),
                                    '%'
                                )
                          )
                          AND (
                                :status = -1
                                OR i.status = :status
                          )
                        ORDER BY trans.create_date DESC
                    """,

            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}inv_transaction trans
                    INNER JOIN {h-schema}item i
                        ON i.company_id = trans.company_id
                       AND i.id = trans.item_id
                    WHERE trans.company_id = :cid
                      AND trans.inv_header_id = :invHeaderId
                      AND (
                            :keyword = '#'
                            OR LOWER(
                                CONCAT(
                                    COALESCE(i.code, ''),
                                    COALESCE(i.name, '')
                                )
                            ) LIKE CONCAT(
                                '%',
                                LOWER(COALESCE(:keyword, '')),
                                '%'
                            )
                      )
                      AND (
                            :status = -1
                            OR i.status = :status
                      )
                    """,

            nativeQuery = true
    )
    Page<ItemTransactionResponse> findByCompanyIdAndInvHeader(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );
     */
    @Query(
            value = """
                        SELECT
                            trans.id AS id,
                            trans.manufactured_at AS manufacturedAt, trans.expired_at AS expiredAt,
                            trans.ref_id AS refId,
                            trans.ref_code AS refCode,
                            trans.ref_header_code AS refHeaderCode,
                            trans.inv_header_id AS invHeaderId,
                            trans.item_id AS itemId,
                            trans.base_unit AS baseUnit,
                            trans.pricing_method AS itemPricingMethod,
                            trans.site_id AS siteId,
                            trans.warehouse_id AS warehouseId,
                            trans.location_id AS locationId,
                            trans.location_path AS locationPath,
                            trans.location_type AS locationType,
                            trans.lot_id AS lotId,
                            lm.code AS lotCode,
                            COALESCE(trans.use_manual_lot, FALSE) AS useManualLot,
                            trans.selected_lot_catalog_id AS selectedLotCatalogId,
                            selected_catalog.code AS selectedLotCatalogCode,
                            trans.coa_id AS coaId,
                            trans.sob_id AS sobId,
                            trans.debit AS debit,
                            trans.credit AS credit,
                            trans.quantity AS quantity,
                            trans.receipt_order_quantity AS receiptOrderQuantity,
                            trans.total_amount AS totalAmount,
                            trans.cost_variance_amount AS costVarianceAmount,
                            trans.adjust_diff_amount AS adjustDiffAmount,
                            trans.unit_cost AS unitCost,
                            trans.unit AS unit,
                            trans.item_packaging_id AS itemPackagingId,
                            trans.packaging_code AS packagingCode,
                            trans.packaging_barcode AS packagingBarcode,
                            trans.packaging_selection_source AS packagingSelectionSource,
                            trans.description AS description,
                            trans.create_by AS createBy,
                            trans.create_date AS createDate,
                            trans.modified_date AS modifiedDate,
                            trans.update_by AS updateBy,
                            COALESCE(iwh.available, 0) AS available,
                            jsonb_build_object(
                                'id', lm.id,
                                'quantity', lm.quantity,
                                'available', COALESCE(lm.available, 0),
                                'unitCost', lm.unit_cost
                            )::text AS lotInfo
                        FROM {h-schema}inv_transaction trans
                        /*
                         * Lấy đúng dòng tồn kho.
                         *
                         * Tồn cấp kho:
                         * - trans.location_id IS NULL
                         * - hoặc trans.location_id = trans.warehouse_id
                         *
                         * Dòng item_warehouse cấp kho:
                         * - iw.location_id IS NULL
                         * - hoặc iw.location_id = iw.warehouse_id
                         *
                         * Tồn theo vị trí:
                         * - trans.location_id <> trans.warehouse_id
                         * - iw.location_id = trans.location_id
                         */
                        LEFT JOIN LATERAL (
                            SELECT
                                iw.id,
                                iw.available,
                                iw.location_id
                            FROM {h-schema}item_warehouse iw
                            WHERE iw.company_id = trans.company_id
                              AND iw.item_id = trans.item_id
                              AND iw.site_id = trans.site_id
                              AND iw.warehouse_id = trans.warehouse_id
                              AND iw.status = 1
                              AND (
                                    (
                                        (
                                            trans.location_id IS NULL
                                            OR trans.location_id = trans.warehouse_id
                                        )
                                        AND
                                        (
                                            iw.location_id IS NULL
                                            OR iw.location_id = iw.warehouse_id
                                        )
                                    )
                                    OR
                                    (
                                        trans.location_id IS NOT NULL
                                        AND trans.location_id <> trans.warehouse_id
                                        AND iw.location_id = trans.location_id
                                    )
                              )
                            ORDER BY
                                CASE
                                    WHEN iw.location_id IS NOT DISTINCT FROM trans.location_id
                                        THEN 0
                                    WHEN iw.location_id = trans.warehouse_id
                                        THEN 1
                                    WHEN iw.location_id IS NULL
                                        THEN 2
                                    ELSE 3
                                END,
                                iw.modified_date DESC NULLS LAST,
                                iw.id DESC
                            LIMIT 1
                        ) iwh ON TRUE
                        LEFT JOIN {h-schema}lot_master lm
                            ON lm.company_id = trans.company_id
                           AND lm.id = trans.lot_id
                        LEFT JOIN {h-schema}lot_catalog selected_catalog
                            ON selected_catalog.company_id = trans.company_id
                           AND selected_catalog.id = trans.selected_lot_catalog_id
                        /*
                         * Lấy danh sách đơn vị quy đổi và tồn khả dụng
                         * theo từng đơn vị.
                         *
                         * Quy ước:
                         * from_unit = đơn vị quy đổi
                         * to_unit   = đơn vị cơ sở
                         * rate      = số đơn vị cơ sở trong 1 from_unit
                         *
                         * Ví dụ:
                         * 1 THUNG = 24 CAI
                         * available THUNG = available CAI / 24
                         */
                        WHERE trans.company_id = :cid
                          AND trans.inv_header_id = :invHeaderId
                          AND trans.item_id IN (:matchingItemIds)
                        ORDER BY trans.create_date DESC
                        """,

            countQuery = """
                    SELECT COUNT(*)
                    FROM {h-schema}inv_transaction trans
                    WHERE trans.company_id = :cid
                      AND trans.inv_header_id = :invHeaderId
                      AND trans.item_id IN (:matchingItemIds)
                    """,

            nativeQuery = true
    )
    Page<ItemTransactionResponse> findByCompanyIdAndInvHeader(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("matchingItemIds") Set<Long> matchingItemIds,
            Pageable pageable
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query(
            value = """
                        SELECT
                            trans.id AS id,
                            trans.manufactured_at AS manufacturedAt, trans.expired_at AS expiredAt,
                            trans.ref_id AS refId,
                            trans.ref_code AS refCode,
                            trans.ref_header_code AS refHeaderCode,
                            trans.inv_header_id AS invHeaderId,
                            trans.item_id AS itemId,
                            i.name AS itemName,
                            i.code AS itemCode,
                            i.unit AS baseUnit,
                            COALESCE(trans.pricing_method, i.pricing_method) AS itemPricingMethod,
                            COALESCE(i.lot_managed, FALSE) AS lotManaged,
                            COALESCE(i.serial_required, FALSE) AS itemSerialRequired,
                            COALESCE(i.serial_supplier_required, FALSE) AS itemSerialSupplierRequired,
                            trans.site_id AS siteId,
                            site.code AS siteCode,
                            trans.warehouse_id AS warehouseId,
                            warehouse.code AS warehouseCode,
                            trans.location_id AS locationId,
                            location.code AS locationCode,
                            trans.location_path AS locationPath,
                            trans.location_type AS locationType,
                            trans.lot_id AS lotId,
                            lm.code AS lotCode,
                            COALESCE(trans.use_manual_lot, FALSE) AS useManualLot,
                            trans.selected_lot_catalog_id AS selectedLotCatalogId,
                            selected_catalog.code AS selectedLotCatalogCode,
                            trans.coa_id AS coaId,
                            trans.sob_id AS sobId,
                            trans.debit AS debit,
                            trans.credit AS credit,
                            trans.quantity AS quantity,
                            trans.total_amount AS totalAmount,
                            trans.cost_variance_amount AS costVarianceAmount,
                            trans.adjust_diff_amount AS adjustDiffAmount,
                            trans.unit_cost AS unitCost,
                            trans.unit AS unit,
                            trans.item_packaging_id AS itemPackagingId,
                            trans.packaging_code AS packagingCode,
                            trans.packaging_barcode AS packagingBarcode,
                            trans.packaging_selection_source AS packagingSelectionSource,
                            trans.description AS description,
                            trans.create_by AS createBy,
                            trans.create_date AS createDate,
                            trans.modified_date AS modifiedDate,
                            trans.update_by AS updateBy,
                            COALESCE(iwh.available, 0) AS available,
                            ex_data.exchanges::text AS exchanges,
                            ex_data.info_exchanges::text AS infoExchanges,
                            jsonb_build_object(
                                'id', lm.id,
                                'quantity', lm.quantity,
                                'available', COALESCE(lm.available, 0),
                                'unitCost', lm.unit_cost
                            )::text AS lotInfo
                        FROM {h-schema}inv_transaction trans
                        INNER JOIN {h-schema}item i
                            ON i.company_id = trans.company_id
                           AND i.id = trans.item_id
                        INNER JOIN {h-schema}site site
                            ON site.company_id = trans.company_id
                           AND site.id = trans.site_id
                        INNER JOIN {h-schema}warehouse warehouse
                            ON warehouse.company_id = trans.company_id
                           AND warehouse.id = trans.warehouse_id
                        LEFT JOIN {h-schema}warehouse_location location
                            ON location.company_id = trans.company_id
                           AND location.id = trans.location_id

                        //
                         * Lấy đúng dòng tồn kho.
                         *
                         * Tồn cấp kho:
                         * - trans.location_id IS NULL
                         * - hoặc trans.location_id = trans.warehouse_id
                         *
                         * Dòng item_warehouse cấp kho:
                         * - iw.location_id IS NULL
                         * - hoặc iw.location_id = iw.warehouse_id
                         *
                         * Tồn theo vị trí:
                         * - trans.location_id <> trans.warehouse_id
                         * - iw.location_id = trans.location_id
                         //
                        LEFT JOIN LATERAL (
                            SELECT
                                iw.id,
                                iw.available,
                                iw.location_id
                            FROM {h-schema}item_warehouse iw
                            WHERE iw.company_id = trans.company_id
                              AND iw.item_id = trans.item_id
                              AND iw.site_id = trans.site_id
                              AND iw.warehouse_id = trans.warehouse_id
                              AND iw.status = 1
                              AND (
                                    (
                                        (
                                            trans.location_id IS NULL
                                            OR trans.location_id = trans.warehouse_id
                                        )
                                        AND
                                        (
                                            iw.location_id IS NULL
                                            OR iw.location_id = iw.warehouse_id
                                        )
                                    )
                                    OR
                                    (
                                        trans.location_id IS NOT NULL
                                        AND trans.location_id <> trans.warehouse_id
                                        AND iw.location_id = trans.location_id
                                    )
                              )
                            ORDER BY
                                CASE
                                    WHEN iw.location_id IS NOT DISTINCT FROM trans.location_id
                                        THEN 0
                                    WHEN iw.location_id = trans.warehouse_id
                                        THEN 1
                                    WHEN iw.location_id IS NULL
                                        THEN 2
                                    ELSE 3
                                END,
                                iw.modified_date DESC NULLS LAST,
                                iw.id DESC
                            LIMIT 1
                        ) iwh ON TRUE
                        LEFT JOIN {h-schema}lot_master lm
                            ON lm.company_id = trans.company_id
                           AND lm.id = trans.lot_id
                        LEFT JOIN {h-schema}lot_catalog selected_catalog
                            ON selected_catalog.company_id = trans.company_id
                           AND selected_catalog.id = trans.selected_lot_catalog_id

                        //
                         * Lấy danh sách đơn vị quy đổi và tồn khả dụng
                         * theo từng đơn vị.
                         *
                         * Quy ước:
                         * from_unit = đơn vị quy đổi
                         * to_unit   = đơn vị cơ sở
                         * rate      = số đơn vị cơ sở trong 1 from_unit
                         *
                         * Ví dụ:
                         * 1 THUNG = 24 CAI
                         * available THUNG = available CAI / 24
                         //
                        LEFT JOIN LATERAL (
                            SELECT
                                jsonb_agg(
                                    unit_data.unit
                                    ORDER BY unit_data.sort_order, unit_data.unit
                                ) AS exchanges,
                                jsonb_agg(
                                    jsonb_build_object(
                                        'unit', unit_data.unit,
                                        'rate', unit_data.rate,
                                        'available',
                                            COALESCE(iwh.available, 0)
                                            / NULLIF(unit_data.rate, 0)
                                    )
                                    ORDER BY unit_data.sort_order, unit_data.unit
                                ) AS info_exchanges
                            FROM (
                                //
                                 * Đơn vị cơ sở.
                                 //
                                SELECT
                                    i.unit::varchar AS unit,
                                    1::numeric AS rate,
                                    0 AS sort_order
                                UNION ALL

                                //
                                 * Các đơn vị quy đổi trực tiếp về đơn vị cơ sở.
                                 //
                                SELECT
                                    exchange_data.unit,
                                    exchange_data.rate,
                                    1 AS sort_order
                                FROM (
                                    SELECT DISTINCT ON (item_ex.from_unit)
                                        item_ex.from_unit::varchar AS unit,
                                        COALESCE(item_ex.rate, 1)::numeric AS rate
                                    FROM {h-schema}item_exchange item_ex
                                    WHERE item_ex.company_id = i.company_id
                                      AND item_ex.item_id = i.id
                                      AND item_ex.status = 1
                                      AND item_ex.from_unit IS NOT NULL
                                      AND item_ex.from_unit <> i.unit
                                      AND item_ex.to_unit = i.unit
                                    ORDER BY
                                        item_ex.from_unit,
                                        item_ex.modified_date DESC NULLS LAST,
                                        item_ex.id DESC
                                ) exchange_data
                            ) unit_data
                        ) ex_data ON TRUE
                        WHERE trans.company_id = :cid
                          AND trans.inv_header_id = :invHeaderId
                          AND (
                                :keyword = '#'
                                OR LOWER(
                                    CONCAT(
                                        COALESCE(i.code, ''),
                                        COALESCE(i.name, '')
                                    )
                                ) LIKE CONCAT(
                                    '%',
                                    LOWER(COALESCE(:keyword, '')),
                                    '%'
                                )
                          )
                          AND (
                                :status = -1
                                OR i.status = :status
                          )
                        ORDER BY trans.create_date DESC
                    """,
            nativeQuery = true
    )
    Stream<ItemTransactionResponse> findByCompanyIdAndInvHeader(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("keyword") String keyword,
            @Param("status") Integer status
    );
     */
    @Query(
            value = """
                        SELECT
                            trans.id AS id,
                            trans.manufactured_at AS manufacturedAt, trans.expired_at AS expiredAt,
                            trans.ref_id AS refId,
                            trans.ref_code AS refCode,
                            trans.ref_header_code AS refHeaderCode,
                            trans.inv_header_id AS invHeaderId,
                            trans.item_id AS itemId,
                            trans.base_unit AS baseUnit,
                            trans.pricing_method AS itemPricingMethod,
                            trans.site_id AS siteId,
                            trans.warehouse_id AS warehouseId,
                            trans.location_id AS locationId,
                            trans.location_path AS locationPath,
                            trans.location_type AS locationType,
                            trans.lot_id AS lotId,
                            lm.code AS lotCode,
                            COALESCE(trans.use_manual_lot, FALSE) AS useManualLot,
                            trans.selected_lot_catalog_id AS selectedLotCatalogId,
                            selected_catalog.code AS selectedLotCatalogCode,
                            trans.coa_id AS coaId,
                            trans.sob_id AS sobId,
                            trans.debit AS debit,
                            trans.credit AS credit,
                            trans.quantity AS quantity,
                            trans.receipt_order_quantity AS receiptOrderQuantity,
                            trans.total_amount AS totalAmount,
                            trans.cost_variance_amount AS costVarianceAmount,
                            trans.adjust_diff_amount AS adjustDiffAmount,
                            trans.unit_cost AS unitCost,
                            trans.unit AS unit,
                            trans.item_packaging_id AS itemPackagingId,
                            trans.packaging_code AS packagingCode,
                            trans.packaging_barcode AS packagingBarcode,
                            trans.packaging_selection_source AS packagingSelectionSource,
                            trans.description AS description,
                            trans.create_by AS createBy,
                            trans.create_date AS createDate,
                            trans.modified_date AS modifiedDate,
                            trans.update_by AS updateBy,
                            COALESCE(iwh.available, 0) AS available,
                            jsonb_build_object(
                                'id', lm.id,
                                'quantity', lm.quantity,
                                'available', COALESCE(lm.available, 0),
                                'unitCost', lm.unit_cost
                            )::text AS lotInfo,
                            trans.is_discount_item AS isDiscountItem
                        FROM {h-schema}inv_transaction trans
                        /*
                         * Lấy đúng dòng tồn kho.
                         *
                         * Tồn cấp kho:
                         * - trans.location_id IS NULL
                         * - hoặc trans.location_id = trans.warehouse_id
                         *
                         * Dòng item_warehouse cấp kho:
                         * - iw.location_id IS NULL
                         * - hoặc iw.location_id = iw.warehouse_id
                         *
                         * Tồn theo vị trí:
                         * - trans.location_id <> trans.warehouse_id
                         * - iw.location_id = trans.location_id
                         */
                        LEFT JOIN LATERAL (
                            SELECT
                                iw.id,
                                iw.available,
                                iw.location_id
                            FROM {h-schema}item_warehouse iw
                            WHERE iw.company_id = trans.company_id
                              AND iw.item_id = trans.item_id
                              AND iw.site_id = trans.site_id
                              AND iw.warehouse_id = trans.warehouse_id
                              AND iw.status = 1
                              AND (
                                    (
                                        (
                                            trans.location_id IS NULL
                                            OR trans.location_id = trans.warehouse_id
                                        )
                                        AND
                                        (
                                            iw.location_id IS NULL
                                            OR iw.location_id = iw.warehouse_id
                                        )
                                    )
                                    OR
                                    (
                                        trans.location_id IS NOT NULL
                                        AND trans.location_id <> trans.warehouse_id
                                        AND iw.location_id = trans.location_id
                                    )
                              )
                            ORDER BY
                                CASE
                                    WHEN iw.location_id IS NOT DISTINCT FROM trans.location_id
                                        THEN 0
                                    WHEN iw.location_id = trans.warehouse_id
                                        THEN 1
                                    WHEN iw.location_id IS NULL
                                        THEN 2
                                    ELSE 3
                                END,
                                iw.modified_date DESC NULLS LAST,
                                iw.id DESC
                            LIMIT 1
                        ) iwh ON TRUE
                        LEFT JOIN {h-schema}lot_master lm
                            ON lm.company_id = trans.company_id
                           AND lm.id = trans.lot_id
                        LEFT JOIN {h-schema}lot_catalog selected_catalog
                            ON selected_catalog.company_id = trans.company_id
                           AND selected_catalog.id = trans.selected_lot_catalog_id
                        /*
                         * Lấy danh sách đơn vị quy đổi và tồn khả dụng
                         * theo từng đơn vị.
                         *
                         * Quy ước:
                         * from_unit = đơn vị quy đổi
                         * to_unit   = đơn vị cơ sở
                         * rate      = số đơn vị cơ sở trong 1 from_unit
                         *
                         * Ví dụ:
                         * 1 THUNG = 24 CAI
                         * available THUNG = available CAI / 24
                         */
                        WHERE trans.company_id = :cid
                          AND trans.inv_header_id = :invHeaderId
                          AND trans.item_id IN (:matchingItemIds)
                        ORDER BY trans.create_date DESC
                        """,
            nativeQuery = true
    )
    Stream<ItemTransactionResponse> findByCompanyIdAndInvHeader(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("matchingItemIds") Set<Long> matchingItemIds
    );

    @Query(value = """
            SELECT
                it.ref_header_code                 AS refHeaderCode,
                it.ref_code                        AS refCode,
                COALESCE(SUM(it.quantity), 0)      AS quantity,
                it.unit                            AS unit,
                lt.unit                            AS baseUnit,
                COALESCE(SUM(lt.quantity), 0)      AS baseQuantity
            FROM {h-schema}inv_transaction it
            INNER JOIN {h-schema}inv_header ih
                    ON ih.id = it.inv_header_id
            LEFT JOIN {h-schema}lot_transaction lt
                   ON lt.inv_transaction_id = it.id
            WHERE it.company_id = :cid
              AND ih.status = :status
              AND ih.transaction = :transaction
              AND it.ref_code IN (:refCodes)
            GROUP BY
                it.ref_header_code,
                it.ref_code,
                it.unit,
                lt.unit
            """, nativeQuery = true)
    Stream<QuantitySummaryResponse> getQuantitySummaryBy(
            @Param("cid") Long cid,
            @Param("status") Integer status,
            @Param("transaction") String transaction,
            @Param("refCodes") Set<String> refCodes
    );

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    @Query("SELECT trans FROM InvTransaction trans JOIN Item item ON item.id = trans.itemId" +
            "    WHERE trans.companyId = :companyId " +
            "       AND item.code = :itemCode " +
            "       AND (item.code LIKE CONCAT('%', :keyword, '%') OR :keyword = '#') " +
            "       AND (-1 = :status OR trans.status = :status) " +
            "    ORDER BY trans.createDate DESC ")
    Page<InvTransaction> findByCompanyIdAndItemCode(
            @Param("companyId") Long companyId,
            @Param("itemCode") String itemCode,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            Pageable pageable
    );
     */
    @Query("SELECT trans FROM InvTransaction trans" +
            "    WHERE trans.companyId = :companyId " +
            "       AND trans.itemId IN :itemIds " +
            "       AND (-1L IN :matchingItemIds OR trans.itemId IN :matchingItemIds) " +
            "       AND (-1 = :status OR trans.status = :status) " +
            "    ORDER BY trans.createDate DESC ")
    Page<InvTransaction> findByCatalogItemIds(
            @Param("companyId") Long companyId,
            @Param("itemIds") Set<Long> itemIds,
            @Param("matchingItemIds") Set<Long> matchingItemIds,
            @Param("status") Integer status,
            Pageable pageable
    );

    /** Giai đoạn 2: projection cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.prdOrdId, trans.prdOrdCode,
                trans.invHeaderId, trans.lotId, lot.code, COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId, it.code, it.unit, it.shelfLife,
                COALESCE(trans.pricingMethod, it.pricingMethod), header.transCode, header.transType, header.transaction, header.transDate,
                trans.siteId, site.code, trans.warehouseId, warehouse.code,
                trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, COALESCE(trans.standardCost, it.standardCost), trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status,
                trans.manufacturedAt, trans.expiredAt, trans.data
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND trans.id IN :ids
              AND (-1 IN (:ignoreIds) OR trans.id NOT IN (:ignoreIds))
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids,
            @Param("ignoreIds") Set<Long> ignoreIds
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id,
                trans.code,
                header.type,
                trans.refId,
                trans.refCode,
                trans.refHeaderCode,
                trans.prdOrdId,
                trans.prdOrdCode,
                trans.invHeaderId,
                trans.lotId,
                lot.code,
                COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId,
                trans.unitBase,
                trans.pricingMethod,
                header.transCode,
                header.transType,
                header.transaction,
                header.transDate,
                trans.siteId,
                trans.warehouseId,
                trans.credit,
                trans.debit,
                trans.coaId,
                trans.sobId,
                trans.locationId,
                trans.locationPath,
                trans.locationType,
                trans.quantity,
                trans.unit,
                trans.itemPackagingId,
                trans.packagingCode,
                trans.packagingBarcode,
                trans.packagingSelectionSource,
                trans.standardCost,
                trans.unitCost,
                trans.totalAmount,
                trans.state,
                trans.description,
                header.status,
                trans.companyId,
                trans.createDate,
                trans.createBy,
                trans.modifiedDate,
                trans.updateBy,
                trans.version,
                trans.status,
                trans.manufacturedAt,
                trans.expiredAt,
                trans.data
            )
            FROM InvTransaction trans
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND trans.id IN :ids
              AND (-1 IN (:ignoreIds) OR trans.id NOT IN (:ignoreIds))
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("ids") Set<Long> ids,
            @Param("ignoreIds") Set<Long> ignoreIds
    );

    /** Giai đoạn 2: projection cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.prdOrdId, trans.prdOrdCode,
                trans.invHeaderId, trans.lotId, lot.code, COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId, it.code, it.unit, it.shelfLife,
                COALESCE(trans.pricingMethod, it.pricingMethod), header.transCode, header.transType, header.transaction, header.transDate,
                trans.siteId, site.code, trans.warehouseId, warehouse.code,
                trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, COALESCE(trans.standardCost, it.standardCost), trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status,
                trans.manufacturedAt, trans.expiredAt, trans.data
            )
            FROM InvTransaction trans
            LEFT JOIN Item it ON it.id = trans.itemId
            INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            INNER JOIN Site site ON site.id = trans.siteId
            INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
            LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND (trans.invHeaderId IN :invHeaderIds)
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> findByHeaderIds(
            @Param("cid") Long cid,
            @Param("invHeaderIds") Set<Long> invHeaderIds
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id,
                trans.code,
                header.type,
                trans.refId,
                trans.refCode,
                trans.refHeaderCode,
                trans.prdOrdId,
                trans.prdOrdCode,
                trans.invHeaderId,
                trans.lotId,
                lot.code,
                COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId,
                trans.unitBase,
                trans.pricingMethod,
                header.transCode,
                header.transType,
                header.transaction,
                header.transDate,
                trans.siteId,
                trans.warehouseId,
                trans.credit,
                trans.debit,
                trans.coaId,
                trans.sobId,
                trans.locationId,
                trans.locationPath,
                trans.locationType,
                trans.quantity,
                trans.unit,
                trans.itemPackagingId,
                trans.packagingCode,
                trans.packagingBarcode,
                trans.packagingSelectionSource,
                trans.standardCost,
                trans.unitCost,
                trans.totalAmount,
                trans.state,
                trans.description,
                header.status,
                trans.companyId,
                trans.createDate,
                trans.createBy,
                trans.modifiedDate,
                trans.updateBy,
                trans.version,
                trans.status,
                trans.manufacturedAt,
                trans.expiredAt,
                trans.data
            )
            FROM InvTransaction trans
            INNER JOIN InvHeader header ON header.id = trans.invHeaderId
            LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND (trans.invHeaderId IN :invHeaderIds)
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> findByHeaderIds(
            @Param("cid") Long cid,
            @Param("invHeaderIds") Set<Long> invHeaderIds
    );

    /**
     * Dòng giao dịch của phiếu xuất kho theo khoảng ngày chứng từ và danh sách item.
     * Loại bỏ chính chứng từ hủy (refType = DOCUMENT-CANCEL); -1 trong itemIds/statuses = không lọc.
     */
    /** Giai đoạn 2: projection cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.prdOrdId, trans.prdOrdCode,
                trans.invHeaderId, trans.lotId, lot.code, COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId, it.code, it.unit, it.shelfLife,
                COALESCE(trans.pricingMethod, it.pricingMethod), header.transCode, header.transType, header.transaction, header.transDate,
                trans.siteId, site.code, trans.warehouseId, warehouse.code,
                trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, COALESCE(trans.standardCost, it.standardCost), trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status,
                trans.manufacturedAt, trans.expiredAt, trans.data
            )
            FROM InvTransaction trans
            INNER JOIN InvHeader header ON header.id = trans.invHeaderId AND header.companyId = trans.companyId
            LEFT JOIN Item it ON it.id = trans.itemId
            INNER JOIN Site site ON site.id = trans.siteId
            INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
            LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
            LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND header.transaction = :transaction
              AND header.documentDate >= :fromDate
              AND header.documentDate <= :toDate
              AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
              AND (-1L IN :itemIds OR trans.itemId IN :itemIds)
              AND (-1 IN :statuses OR header.status IN :statuses)
            ORDER BY header.documentDate ASC, header.code ASC, trans.createDate ASC, trans.id ASC
            """)
    Stream<InvTransactionDTO> findGoodsIssueTransactions(
            @Param("cid") Long cid,
            @Param("transaction") String transaction,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") Set<Long> itemIds,
            @Param("statuses") Set<Integer> statuses
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id,
                trans.code,
                header.type,
                trans.refId,
                trans.refCode,
                trans.refHeaderCode,
                trans.prdOrdId,
                trans.prdOrdCode,
                trans.invHeaderId,
                trans.lotId,
                lot.code,
                COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId,
                trans.unitBase,
                trans.pricingMethod,
                header.transCode,
                header.transType,
                header.transaction,
                header.transDate,
                trans.siteId,
                trans.warehouseId,
                trans.credit,
                trans.debit,
                trans.coaId,
                trans.sobId,
                trans.locationId,
                trans.locationPath,
                trans.locationType,
                trans.quantity,
                trans.unit,
                trans.itemPackagingId,
                trans.packagingCode,
                trans.packagingBarcode,
                trans.packagingSelectionSource,
                trans.standardCost,
                trans.unitCost,
                trans.totalAmount,
                trans.state,
                trans.description,
                header.status,
                trans.companyId,
                trans.createDate,
                trans.createBy,
                trans.modifiedDate,
                trans.updateBy,
                trans.version,
                trans.status,
                trans.manufacturedAt,
                trans.expiredAt,
                trans.data
            )
            FROM InvTransaction trans
            INNER JOIN InvHeader header ON header.id = trans.invHeaderId AND header.companyId = trans.companyId
            LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND header.transaction = :transaction
              AND header.documentDate >= :fromDate
              AND header.documentDate <= :toDate
              AND (header.refType IS NULL OR header.refType <> 'DOCUMENT-CANCEL')
              AND (-1L IN :itemIds OR trans.itemId IN :itemIds)
              AND (-1 IN :statuses OR header.status IN :statuses)
            ORDER BY header.documentDate ASC, header.code ASC, trans.createDate ASC, trans.id ASC
            """)
    Stream<InvTransactionDTO> findGoodsIssueTransactions(
            @Param("cid") Long cid,
            @Param("transaction") String transaction,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") Set<Long> itemIds,
            @Param("statuses") Set<Integer> statuses
    );

    /** Giai đoạn 2: projection cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.invHeaderId, trans.lotId, lot.code, COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId, item.code, item.name, item.unit, item.shelfLife,
                COALESCE(trans.pricingMethod, item.pricingMethod),
                header.transCode, header.transType, header.transaction, header.transDate,
                trans.siteId, site.code, site.name,
                trans.warehouseId, warehouse.code, warehouse.name,
                trans.credit, trans.debit, trans.coaId, trans.sobId,
                trans.locationId, location.code, location.name,
                trans.toSiteId, toSite.code, toSite.name,
                trans.toWarehouseId, toWarehouse.code, toWarehouse.name,
                trans.toLocationId, toLocation.code, toLocation.name,
                trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource,
                COALESCE(trans.standardCost, item.standardCost),
                trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status,
                trans.manufacturedAt, trans.expiredAt, trans.data
            )
            FROM InvTransaction trans
            INNER JOIN InvHeader header
                ON header.id = trans.invHeaderId
               AND header.companyId = trans.companyId
            INNER JOIN Item item
                ON item.id = trans.itemId AND item.companyId = trans.companyId
            INNER JOIN Site site
                ON site.id = trans.siteId AND site.companyId = trans.companyId
            INNER JOIN Warehouse warehouse
                ON warehouse.id = trans.warehouseId AND warehouse.companyId = trans.companyId
            LEFT JOIN WarehouseLocation location
                ON location.id = trans.locationId AND location.companyId = trans.companyId
            LEFT JOIN Site toSite
                ON toSite.id = trans.toSiteId AND toSite.companyId = trans.companyId
            LEFT JOIN Warehouse toWarehouse
                ON toWarehouse.id = trans.toWarehouseId AND toWarehouse.companyId = trans.companyId
            LEFT JOIN WarehouseLocation toLocation
                ON toLocation.id = trans.toLocationId AND toLocation.companyId = trans.companyId
            LEFT JOIN LotMaster lot
                ON lot.id = trans.lotId AND lot.companyId = trans.companyId
            WHERE trans.companyId = :cid
              AND trans.invHeaderId IN :invHeaderIds
              AND UPPER(header.transaction) = UPPER(:transactionType)
            ORDER BY trans.createDate ASC, trans.id ASC
            """)
    Stream<InvTransactionDTO> findTransferByHeaderIds(
            @Param("cid") Long cid,
            @Param("invHeaderIds") Set<Long> invHeaderIds,
            @Param("transactionType") String transactionType);
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id,
                trans.code,
                header.type,
                trans.refId,
                trans.refCode,
                trans.refHeaderCode,
                trans.invHeaderId,
                trans.lotId,
                lot.code,
                COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId,
                trans.unitBase,
                trans.pricingMethod,
                header.transCode,
                header.transType,
                header.transaction,
                header.transDate,
                trans.siteId,
                trans.warehouseId,
                trans.credit,
                trans.debit,
                trans.coaId,
                trans.sobId,
                trans.locationId,
                trans.toSiteId,
                trans.toWarehouseId,
                trans.toLocationId,
                trans.locationPath,
                trans.locationType,
                trans.quantity,
                trans.unit,
                trans.itemPackagingId,
                trans.packagingCode,
                trans.packagingBarcode,
                trans.packagingSelectionSource,
                trans.standardCost,
                trans.unitCost,
                trans.totalAmount,
                trans.state,
                trans.description,
                header.status,
                trans.companyId,
                trans.createDate,
                trans.createBy,
                trans.modifiedDate,
                trans.updateBy,
                trans.version,
                trans.status,
                trans.manufacturedAt,
                trans.expiredAt,
                trans.data
            )
            FROM InvTransaction trans
            INNER JOIN InvHeader header
                ON header.id = trans.invHeaderId
               AND header.companyId = trans.companyId
            LEFT JOIN LotMaster lot
                ON lot.id = trans.lotId AND lot.companyId = trans.companyId
            WHERE trans.companyId = :cid
              AND trans.invHeaderId IN :invHeaderIds
              AND UPPER(header.transaction) = UPPER(:transactionType)
            ORDER BY trans.createDate ASC, trans.id ASC
            """)
    Stream<InvTransactionDTO> findTransferByHeaderIds(
            @Param("cid") Long cid,
            @Param("invHeaderIds") Set<Long> invHeaderIds,
            @Param("transactionType") String transactionType);

    /** Giai đoạn 2: projection cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.prdOrdId, trans.prdOrdCode,
                trans.invHeaderId, trans.lotId, lot.code, COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId, it.code, it.unit, it.shelfLife,
                COALESCE(trans.pricingMethod, it.pricingMethod), header.transCode, header.transType, header.transaction, header.transDate,
                trans.siteId, site.code, trans.warehouseId, warehouse.code,
                trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, COALESCE(trans.standardCost, it.standardCost), trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status,
                trans.manufacturedAt, trans.expiredAt, trans.data
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND it.status = 1
              AND trans.invHeaderId = :invHeaderId
              AND (it.stock IS NOT NULL AND it.stock = :stock)
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getInvTransactionDTOsBy(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId,
            @Param("stock") Boolean stock);
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id,
                trans.code,
                header.type,
                trans.refId,
                trans.refCode,
                trans.refHeaderCode,
                trans.prdOrdId,
                trans.prdOrdCode,
                trans.invHeaderId,
                trans.lotId,
                lot.code,
                COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId,
                trans.unitBase,
                trans.pricingMethod,
                header.transCode,
                header.transType,
                header.transaction,
                header.transDate,
                trans.siteId,
                trans.warehouseId,
                trans.credit,
                trans.debit,
                trans.coaId,
                trans.sobId,
                trans.locationId,
                trans.locationPath,
                trans.locationType,
                trans.quantity,
                trans.unit,
                trans.itemPackagingId,
                trans.packagingCode,
                trans.packagingBarcode,
                trans.packagingSelectionSource,
                trans.standardCost,
                trans.unitCost,
                trans.totalAmount,
                trans.state,
                trans.description,
                header.status,
                trans.companyId,
                trans.createDate,
                trans.createBy,
                trans.modifiedDate,
                trans.updateBy,
                trans.version,
                trans.status,
                trans.manufacturedAt,
                trans.expiredAt,
                trans.data
            )
            FROM InvTransaction trans
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND trans.invHeaderId = :invHeaderId
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> findStockCandidatesByHeaderId(
            @Param("cid") Long cid,
            @Param("invHeaderId") Long invHeaderId);

    /** Giai đoạn 2: projection cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.prdOrdId, trans.prdOrdCode,
                trans.invHeaderId, trans.lotId, lot.code, COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId, it.code, it.unit, it.shelfLife,
                COALESCE(trans.pricingMethod, it.pricingMethod), header.transCode, header.transType, header.transaction, header.transDate,
                trans.siteId, site.code, trans.warehouseId, warehouse.code,
                trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, COALESCE(trans.standardCost, it.standardCost), trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status,
                trans.manufacturedAt, trans.expiredAt, trans.data
            )
            FROM InvTransaction trans
                INNER JOIN Item it ON it.id = trans.itemId
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND (trans.refCode IN :refCodes)
              AND header.status = :status
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getListByRefCode(
            @Param("cid") Long cid,
            @Param("refCodes") Set<String> refCodes,
            @Param("status") Integer status
    );
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id,
                trans.code,
                header.type,
                trans.refId,
                trans.refCode,
                trans.refHeaderCode,
                trans.prdOrdId,
                trans.prdOrdCode,
                trans.invHeaderId,
                trans.lotId,
                lot.code,
                COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId,
                trans.unitBase,
                trans.pricingMethod,
                header.transCode,
                header.transType,
                header.transaction,
                header.transDate,
                trans.siteId,
                trans.warehouseId,
                trans.credit,
                trans.debit,
                trans.coaId,
                trans.sobId,
                trans.locationId,
                trans.locationPath,
                trans.locationType,
                trans.quantity,
                trans.unit,
                trans.itemPackagingId,
                trans.packagingCode,
                trans.packagingBarcode,
                trans.packagingSelectionSource,
                trans.standardCost,
                trans.unitCost,
                trans.totalAmount,
                trans.state,
                trans.description,
                header.status,
                trans.companyId,
                trans.createDate,
                trans.createBy,
                trans.modifiedDate,
                trans.updateBy,
                trans.version,
                trans.status,
                trans.manufacturedAt,
                trans.expiredAt,
                trans.data
            )
            FROM InvTransaction trans
                INNER JOIN InvHeader header ON header.id = trans.invHeaderId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND (trans.refCode IN :refCodes)
              AND header.status = :status
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> getListByRefCode(
            @Param("cid") Long cid,
            @Param("refCodes") Set<String> refCodes,
            @Param("status") Integer status
    );

    /** Giai đoạn 2: query danh mục cũ; hàm không còn caller chỉ giữ để đối chiếu.
    @Query(value = """
                SELECT
                    item.code               AS sourceItemCode,
                    it.ref_header_code      AS sourceCode,
                    it.ref_id               AS sourceTransId,
                    'GR'                    AS sourceType,
                    ih.code                 AS targetCode,
                    it.id                   AS targetTransId,
                    'INV-GR'                AS targetType,
                    item.id                 AS targetItemId,
                    item.code               AS targetItemCode,
                    it.unit                 AS unit,
                    it.quantity             AS quantity
                FROM {h-schema}inv_header ih
                INNER JOIN {h-schema}inv_transaction it
                    ON it.inv_header_id = ih.id AND it.company_id = ih.company_id
                INNER JOIN {h-schema}item item
                    ON item.id = it.item_id AND item.company_id = it.company_id
                WHERE ih.company_id = :cid
                  AND (ih.code IN :codes)
                  AND (ih.application = 'scm-po-service')
                  AND it.status <> 0
                  AND it.ref_id IS NOT NULL
                  AND it.ref_header_code IS NOT NULL
            """, nativeQuery = true)
    Stream<RefUsageProjection> getInfoCancelDocumentByRefUsageGRPO(
            Long cid,
            Set<String> codes
    );
     */

    @Query(value = """
            SELECT
                   line.ref_header_code AS sourceCode,
                   line.ref_id AS sourceTransId,
                   'GR' AS sourceType,
                   header.code AS targetCode,
                   line.id AS targetTransId,
                   'INV-GR' AS targetType,
                   line.item_id AS targetItemId,
                   line.unit AS unit,
                   line.quantity AS quantity
            FROM {h-schema}inv_header header
            JOIN {h-schema}inv_transaction line
              ON line.inv_header_id = header.id
             AND line.company_id = header.company_id
            WHERE header.company_id = :cid
              AND header.code IN (:codes)
              AND header.application = 'scm-po-service'
              AND line.status <> 0
              AND line.ref_id IS NOT NULL
              AND line.ref_header_code IS NOT NULL
            """, nativeQuery = true)
    Stream<RefUsageProjection> getInfoCancelDocumentByRefUsageGRPO(
            @Param("cid") Long cid,
            @Param("codes") Set<String> codes
    );


    /**
     * Lấy inbound/outbound SL+GT từ inv_transaction cho báo cáo xuất nhập tồn theo site.
     * <p>
     * CHÚ Ý QUAN TRỌNG: inv_transaction chỉ được tạo khi phiếu đến từ service ngoài
     * (scm-po-service, scm-so-service) qua luồng calculateSync (isSourceOther=true).
     * Phiếu tạo thủ công trực tiếp trên UI INV (GR, GI, ADJ tự tạo) KHÔNG có inv_transaction.
     * Điều này ảnh hưởng đến độ đầy đủ của dữ liệu — cần monitor và bổ sung nếu cần.
     * <p>
     * Loại trừ TRANSFER vì:
     * - TRANSFER cùng site: xử lý riêng (bỏ qua, net SL/GT = 0)
     * - TRANSFER khác site: xử lý riêng qua lot_transaction SOURCE/TARGET
     * <p>
     * SPLIT/MERGE tự nhiên bị loại vì không tạo inv_transaction.
     * <p>
     * Direction (inbound/outbound) xác định theo inv_header.transaction:
     * INBOUND : GR, GR-PO, GI-RET, SR, ADJ-IN
     * OUTBOUND: GI, GI-SO, SI, ADJ-OUT
     * <p>
     * Kết quả: [item_id, site_id, inbound_qty, inbound_amt, outbound_qty, outbound_amt]
     */
    @Query(value = """
            SELECT
                it.item_id,
                it.site_id,
                SUM(CASE WHEN ih.transaction IN (:inboundTypes)
                         THEN COALESCE(it.quantity, 0) ELSE 0 END) AS inbound_qty,
                SUM(CASE WHEN ih.transaction IN (:inboundTypes)
                         THEN COALESCE(it.total_amount, 0) ELSE 0 END) AS inbound_amt,
                SUM(CASE WHEN ih.transaction IN (:outboundTypes)
                         THEN COALESCE(it.quantity, 0) ELSE 0 END) AS outbound_qty,
                SUM(CASE WHEN ih.transaction IN (:outboundTypes)
                         THEN COALESCE(it.total_amount, 0) ELSE 0 END) AS outbound_amt
            FROM scm_inv_service.inv_transaction it
            JOIN scm_inv_service.inv_header ih ON ih.id = it.inv_header_id
                AND ih.company_id = :companyId AND ih.status = 1
                AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                AND ih.transaction NOT IN (:transferTypes)
                AND (ih.canceled IS NULL OR ih.canceled = FALSE)
                AND (ih.ref_type IS NULL OR ih.ref_type != 'DOCUMENT-CANCEL')
            WHERE it.company_id = :companyId
              AND (:itemIdsEmpty = true OR it.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR it.site_id IN (:siteIds))
            GROUP BY it.item_id, it.site_id
            """, nativeQuery = true)
    List<Object[]> findInboundOutboundBySiteInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("inboundTypes") List<String> inboundTypes,
            @Param("outboundTypes") List<String> outboundTypes,
            @Param("transferTypes") List<String> transferTypes
    );

    /**
     * Gộp gap [gapStart, fromDate) và period [fromDate, toDate) vào 1 query duy nhất.
     * Tránh 2 roundtrips riêng biệt cho gap và period.
     * <p>
     * Kết quả: [item_id, site_id,
     * gap_net_qty, gap_net_amt,
     * period_inbound_qty, period_inbound_amt,
     * period_outbound_qty, period_outbound_amt]
     */
    @Query(value = """
            SELECT
                it.item_id,
                it.site_id,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND ih.transaction IN (:inboundTypes)  THEN COALESCE(it.quantity, 0) ELSE 0 END)
              - SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND ih.transaction IN (:outboundTypes) THEN COALESCE(it.quantity, 0) ELSE 0 END)
                AS gap_net_qty,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND ih.transaction IN (:inboundTypes)  THEN COALESCE(it.total_amount, 0) ELSE 0 END)
              - SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND ih.transaction IN (:outboundTypes) THEN COALESCE(it.total_amount, 0) ELSE 0 END)
                AS gap_net_amt,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND ih.transaction IN (:inboundTypes)  THEN COALESCE(it.quantity, 0) ELSE 0 END)
                AS period_inbound_qty,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND ih.transaction IN (:inboundTypes)  THEN COALESCE(it.total_amount, 0) ELSE 0 END)
                AS period_inbound_amt,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND ih.transaction IN (:outboundTypes) THEN COALESCE(it.quantity, 0) ELSE 0 END)
                AS period_outbound_qty,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND ih.transaction IN (:outboundTypes) THEN COALESCE(it.total_amount, 0) ELSE 0 END)
                AS period_outbound_amt
            FROM scm_inv_service.inv_transaction it
            JOIN scm_inv_service.inv_header ih ON ih.id = it.inv_header_id
                AND ih.company_id = :companyId AND ih.status = 1
                AND ih.trans_date >= :gapStart AND ih.trans_date < :toDate
                AND ih.transaction NOT IN (:transferTypes)
                AND (ih.canceled IS NULL OR ih.canceled = FALSE)
                AND (ih.ref_type IS NULL OR ih.ref_type != 'DOCUMENT-CANCEL')
            WHERE it.company_id = :companyId
              AND (:itemIdsEmpty = true OR it.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR it.site_id IN (:siteIds))
            GROUP BY it.item_id, it.site_id
            """, nativeQuery = true)
    List<Object[]> findGapAndPeriodBySiteInRange(
            @Param("companyId") Long companyId,
            @Param("gapStart") Instant gapStart,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("inboundTypes") List<String> inboundTypes,
            @Param("outboundTypes") List<String> outboundTypes,
            @Param("transferTypes") List<String> transferTypes
    );

    @Query(value = """
            SELECT
                it.item_id,
                it.site_id,
                it.warehouse_id,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND ih.transaction IN (:inboundTypes)  THEN COALESCE(it.quantity, 0) ELSE 0 END)
              - SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND ih.transaction IN (:outboundTypes) THEN COALESCE(it.quantity, 0) ELSE 0 END)
                AS gap_net_qty,
                SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND ih.transaction IN (:inboundTypes)  THEN COALESCE(it.total_amount, 0) ELSE 0 END)
              - SUM(CASE WHEN ih.trans_date >= :gapStart AND ih.trans_date < :fromDate
                              AND ih.transaction IN (:outboundTypes) THEN COALESCE(it.total_amount, 0) ELSE 0 END)
                AS gap_net_amt,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND ih.transaction IN (:inboundTypes)  THEN COALESCE(it.quantity, 0) ELSE 0 END)
                AS period_inbound_qty,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND ih.transaction IN (:inboundTypes)  THEN COALESCE(it.total_amount, 0) ELSE 0 END)
                AS period_inbound_amt,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND ih.transaction IN (:outboundTypes) THEN COALESCE(it.quantity, 0) ELSE 0 END)
                AS period_outbound_qty,
                SUM(CASE WHEN ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                              AND ih.transaction IN (:outboundTypes) THEN COALESCE(it.total_amount, 0) ELSE 0 END)
                AS period_outbound_amt
            FROM scm_inv_service.inv_transaction it
            JOIN scm_inv_service.inv_header ih ON ih.id = it.inv_header_id
                AND ih.company_id = :companyId AND ih.status = 1
                AND ih.trans_date >= :gapStart AND ih.trans_date < :toDate
                AND ih.transaction NOT IN (:transferTypes)
                AND (ih.canceled IS NULL OR ih.canceled = FALSE)
                AND (ih.ref_type IS NULL OR ih.ref_type != 'DOCUMENT-CANCEL')
            WHERE it.company_id = :companyId
              AND (:itemIdsEmpty = true OR it.item_id IN (:itemIds))
              AND (:siteIdsEmpty = true OR it.site_id IN (:siteIds))
              AND (:warehouseIdsEmpty = true OR it.warehouse_id IN (:warehouseIds))
            GROUP BY it.item_id, it.site_id, it.warehouse_id
            """, nativeQuery = true)
    List<Object[]> findGapAndPeriodByWarehouseInRange(
            @Param("companyId") Long companyId,
            @Param("gapStart") Instant gapStart,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("itemIdsEmpty") boolean itemIdsEmpty,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("warehouseIds") List<Long> warehouseIds,
            @Param("warehouseIdsEmpty") boolean warehouseIdsEmpty,
            @Param("inboundTypes") List<String> inboundTypes,
            @Param("outboundTypes") List<String> outboundTypes,
            @Param("transferTypes") List<String> transferTypes
    );


    /**
     * Trả về từng dòng giao dịch chi tiết trong khoảng [fromDate, toDate) cho stock card.
     * Loại trừ TRANSFER và chứng từ hủy.
     * <p>
     * Kết quả: [item_id(0), site_id(1), action(2), command(3=INCREASE/DECREASE),
     * qty(4), amount(5), header_id(6), header_code(7), description(8), trans_date(9)]
     */
    @Query(value = """
            SELECT
                it.item_id,
                it.site_id,
                ih.transaction                                                       AS action,
                CASE WHEN ih.transaction IN (:inboundTypes) THEN 'INCREASE'
                     ELSE 'DECREASE' END                                             AS command,
                it.quantity,
                it.total_amount,
                ih.id,
                ih.code,
                it.description,
                ih.trans_date
            FROM scm_inv_service.inv_transaction it
            JOIN scm_inv_service.inv_header ih ON ih.id = it.inv_header_id
                AND ih.company_id = :companyId AND ih.status = 1
                AND ih.trans_date >= :fromDate AND ih.trans_date < :toDate
                AND ih.transaction NOT IN (:transferTypes)
                AND (ih.canceled IS NULL OR ih.canceled = FALSE)
                AND (ih.ref_type IS NULL OR ih.ref_type != 'DOCUMENT-CANCEL')
            WHERE it.company_id = :companyId
              AND it.item_id IN (:itemIds)
              AND (:siteIdsEmpty = true OR it.site_id IN (:siteIds))
            ORDER BY it.item_id, it.site_id, ih.trans_date
            """, nativeQuery = true)
    List<Object[]> findDetailRowsByItemSiteInRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("itemIds") List<Long> itemIds,
            @Param("siteIds") List<Long> siteIds,
            @Param("siteIdsEmpty") boolean siteIdsEmpty,
            @Param("inboundTypes") List<String> inboundTypes,
            @Param("outboundTypes") List<String> outboundTypes,
            @Param("transferTypes") List<String> transferTypes
    );
    // itemIds luôn có giá trị (itemCodes bắt buộc trong stock card) — không cần itemIdsEmpty

    /**
    @Query("""
                SELECT new com.xdp.inv.dto.PeriodicCostTransaction(
                    trans.id,
                    warehouse.code,
                    warehouse.id,
                    lot.code,
                    lot.id,
                    trans.description,
                    it.code,
                    it.id,
                    site.code,
                    site.id,
                    trans.unit,
                    trans.quantity,
                    trans.totalAmount,
                    header.transDate,
                    header.transaction
                )
                FROM InvTransaction trans
                JOIN InvHeader header ON header.id = trans.invHeaderId
                JOIN Item it ON it.id = trans.itemId
                JOIN Site site ON site.id = trans.siteId
                JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
                JOIN Category c ON c.id = it.goodsTypeId
                WHERE header.companyId = :companyId
                  AND header.status = 1
                  AND header.transDate >= :fromDate
                  AND header.transDate < :toDate
                  AND header.transaction = :type
                  AND it.pricingMethod = :pricingMethod
                  AND c.itemType <> 'service'
                  AND NOT EXISTS (
                      SELECT 1
                      FROM InvHeader cancelHeader
                      WHERE cancelHeader.companyId = header.companyId
                        AND cancelHeader.refType = 'DOCUMENT-CANCEL'
                        AND cancelHeader.refCode = header.code
                       )
                ORDER BY header.transDate ASC
            """)
    List<PeriodicCostTransaction> findAllByTypeAndDateRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("type") String type,
            @Param("pricingMethod") String pricingMethod

    );
    */

    @Query("""
                SELECT new com.xdp.inv.dto.PeriodicCostTransaction(
                    trans.id,
                    trans.warehouseId,
                    lot.code,
                    lot.id,
                    trans.description,
                    trans.itemId,
                    trans.siteId,
                    trans.unit,
                    trans.quantity,
                    trans.totalAmount,
                    header.transDate,
                    header.transaction
                )
                FROM InvTransaction trans
                JOIN InvHeader header ON header.id = trans.invHeaderId AND header.companyId = trans.companyId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId AND lot.companyId = trans.companyId
                WHERE header.companyId = :companyId
                  AND header.status = 1
                  AND (header.canceled IS NULL OR header.canceled = false)
                  AND (header.refType IS NULL OR header.refType NOT IN ('DOCUMENT-CANCEL', 'DOCUMENT-REPOST'))
                  AND (trans.status IS NULL OR trans.status <> 0)
                  AND header.transDate >= :fromDate
                  AND header.transDate < :toDate
                  AND header.transaction IN :types
                  AND NOT EXISTS (
                      SELECT 1
                      FROM InvHeader cancelOrRepost
                      WHERE cancelOrRepost.companyId = header.companyId
                        AND cancelOrRepost.refType IN ('DOCUMENT-CANCEL', 'DOCUMENT-REPOST')
                        AND cancelOrRepost.refCode = header.code
                  )
                ORDER BY header.transDate ASC
                """)
    List<PeriodicCostTransaction> findAllByTypesAndDateRange(
            @Param("companyId") Long companyId,
            @Param("fromDate") Instant fromDate,
            @Param("toDate") Instant toDate,
            @Param("types") Set<String> types
    );


    /**
    @Query("""
            SELECT t.id AS id, t.invHeaderId AS headerId, h.code AS headerCode,
                   t.itemId AS itemId, item.code AS itemCode, item.name AS itemName,
                   t.unit AS unit, t.quantity AS quantity, t.unitCost AS unitCost,
                   t.totalAmount AS totalAmount, t.warehouseId AS warehouseId, t.siteId AS siteId,
                   t.refCode AS refCode, t.refHeaderCode AS refHeaderCode, t.description AS description,
                   COALESCE((
                       SELECT SUM(u.quantity)
                       FROM RefUsage u
                       WHERE u.companyId = :companyId
                         AND u.sourceLineId = t.id
                         AND u.targetType IN ('INVOICE_AP', 'INVOICE_AP_IMPORT')
                         AND u.state <> 'CANCELLED'
                   ), 0) AS invoiceUsedQuantity
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            LEFT JOIN Item item ON item.id = t.itemId AND item.companyId = t.companyId
            WHERE t.companyId = :companyId
              AND t.invHeaderId IN :headerIds
              AND (t.status IS NULL OR t.status = 1)
            ORDER BY t.invHeaderId ASC, t.id ASC
            """)
    List<InvReceiptDetailProjection> findReceiptDetailsForInvoice(
            @Param("companyId") Long companyId,
            @Param("headerIds") Collection<Long> headerIds
    );
    */

    @Query("""
            SELECT t.id AS id, t.invHeaderId AS headerId, h.code AS headerCode,
                   t.itemId AS itemId,
                   t.unit AS unit, t.quantity AS quantity, t.unitCost AS unitCost,
                   t.totalAmount AS totalAmount, t.warehouseId AS warehouseId, t.siteId AS siteId,
                   t.refCode AS refCode, t.refHeaderCode AS refHeaderCode, t.description AS description,
                   COALESCE((
                       SELECT SUM(u.quantity)
                       FROM RefUsage u
                       WHERE u.companyId = :companyId
                         AND u.sourceLineId = t.id
                         AND u.targetType IN ('INVOICE_AP', 'INVOICE_AP_IMPORT')
                         AND u.state <> 'CANCELLED'
                   ), 0) AS invoiceUsedQuantity,
                   COALESCE(t.isDiscountItem, false) AS isDiscountItem
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            WHERE t.companyId = :companyId
              AND t.invHeaderId IN :headerIds
              AND (t.status IS NULL OR t.status = 1)
            ORDER BY t.invHeaderId ASC, t.id ASC
            """)
    List<InvReceiptDetailProjection> findReceiptDetailsForInvoice(
            @Param("companyId") Long companyId,
            @Param("headerIds") Collection<Long> headerIds
    );

    /** Query cũ lấy metadata Item từ Kho, giữ đối chiếu khi chuyển sang MD.
    @Query("""
            SELECT t.id AS id, t.invHeaderId AS headerId, h.code AS headerCode,
                   t.itemId AS itemId, item.code AS itemCode, item.name AS itemName,
                   t.unit AS unit, t.quantity AS quantity, t.unitCost AS unitCost,
                   t.totalAmount AS totalAmount, t.warehouseId AS warehouseId, t.siteId AS siteId,
                   t.refCode AS refCode, t.refHeaderCode AS refHeaderCode, t.description AS description,
                   COALESCE((
                       SELECT SUM(u.quantity)
                       FROM RefUsage u
                       WHERE u.companyId = :companyId
                         AND u.sourceLineId = t.id
                         AND u.targetType IN ('INVOICE_AR', 'INVOICE_AR_EXPORT')
                         AND u.state <> 'CANCELLED'
                   ), 0) AS invoiceUsedQuantity
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            LEFT JOIN Item item ON item.id = t.itemId AND item.companyId = t.companyId
            WHERE t.companyId = :companyId
              AND t.invHeaderId IN :headerIds
              AND (t.status IS NULL OR t.status = 1)
            ORDER BY t.invHeaderId ASC, t.id ASC
            """)
    List<InvReceiptDetailProjection> findIssueDetailsForInvoice(
            @Param("companyId") Long companyId,
            @Param("headerIds") Collection<Long> headerIds
    );
    */

    @Query("""
            SELECT t.id AS id, t.invHeaderId AS headerId, h.code AS headerCode,
                   t.itemId AS itemId,
                   t.unit AS unit, t.quantity AS quantity, t.unitCost AS unitCost,
                   t.totalAmount AS totalAmount, t.warehouseId AS warehouseId, t.siteId AS siteId,
                   t.refCode AS refCode, t.refHeaderCode AS refHeaderCode, t.description AS description,
                   COALESCE((
                       SELECT SUM(u.quantity)
                       FROM RefUsage u
                       WHERE u.companyId = :companyId
                         AND u.sourceLineId = t.id
                         AND u.targetType IN ('INVOICE_AR', 'INVOICE_AR_EXPORT')
                         AND u.state <> 'CANCELLED'
                   ), 0) AS invoiceUsedQuantity
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            WHERE t.companyId = :companyId
              AND t.invHeaderId IN :headerIds
              AND (t.status IS NULL OR t.status = 1)
            ORDER BY t.invHeaderId ASC, t.id ASC
            """)
    List<InvReceiptDetailProjection> findIssueDetailsForInvoice(
            @Param("companyId") Long companyId,
            @Param("headerIds") Collection<Long> headerIds
    );

    @Query("""
            SELECT t.id AS id, t.invHeaderId AS headerId, h.code AS headerCode,
                   t.itemId AS itemId, item.code AS itemCode, item.name AS itemName,
                   t.unit AS unit, t.quantity AS quantity, t.unitCost AS unitCost,
                   t.totalAmount AS totalAmount, t.warehouseId AS warehouseId, t.siteId AS siteId,
                   t.refCode AS refCode, t.refHeaderCode AS refHeaderCode, t.description AS description,
                   COALESCE((
                       SELECT SUM(u.quantity)
                       FROM RefUsage u
                       WHERE u.companyId = :companyId
                         AND u.sourceLineId = t.id
                         AND u.targetType IN ('INVOICE_AP', 'INVOICE_AP_IMPORT')
                         AND u.state <> 'CANCELLED'
                   ), 0) AS invoiceUsedQuantity
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            LEFT JOIN Item item ON item.id = t.itemId AND item.companyId = t.companyId
            WHERE t.companyId = :companyId
              AND t.id IN :ids
              AND (t.status IS NULL OR t.status = 1)
            ORDER BY t.invHeaderId ASC, t.id ASC
            """)
    List<InvReceiptDetailProjection> findReceiptDetailsByIds(
            @Param("companyId") Long companyId,
            @Param("ids") Collection<Long> ids
    );

    List<InvTransaction> findByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);


    @Query("""
            SELECT t.id AS id, t.quantity AS quantity
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            WHERE t.companyId = :companyId
              AND t.id IN :ids
              AND h.status = 1
              AND (h.canceled IS NULL OR h.canceled = FALSE)
              AND h.status <> 4
              AND (h.refType IS NULL OR h.refType <> 'DOCUMENT-CANCEL')
              AND NOT EXISTS (
                  SELECT 1 FROM InvHeader c
                  WHERE c.companyId = h.companyId
                    AND c.refType = 'DOCUMENT-CANCEL'
                    AND c.refCode = h.code
              )
              AND (t.status IS NULL OR t.status = 1)
            """)
    List<ActualReceiptQtyProjection> findActualQuantitiesByInvTransactionIds(
            @Param("companyId") Long companyId,
            @Param("ids") Collection<Long> ids
    );

    @Query("""
            SELECT t.refId AS id, SUM(t.quantity) AS quantity
            FROM InvTransaction t
            JOIN InvHeader h ON h.id = t.invHeaderId AND h.companyId = t.companyId
            WHERE t.companyId = :companyId
              AND t.refId IN :grTransactionIds
              AND h.status = 1
              AND (h.canceled IS NULL OR h.canceled = FALSE)
              AND h.status <> 4
              AND (h.refType IS NULL OR h.refType <> 'DOCUMENT-CANCEL')
              AND NOT EXISTS (
                  SELECT 1 FROM InvHeader c
                  WHERE c.companyId = h.companyId
                    AND c.refType = 'DOCUMENT-CANCEL'
                    AND c.refCode = h.code
              )
              AND (t.status IS NULL OR t.status = 1)
            GROUP BY t.refId
            """)
    List<ActualReceiptQtyProjection> findActualQuantitiesByGrTransactionIds(
            @Param("companyId") Long companyId,
            @Param("grTransactionIds") Collection<Long> grTransactionIds
    );

    /** Chi tiết nội bộ của snapshot chưa INSERT header; không dùng cho API đọc chứng từ. */
    /** Giai đoạn 2: projection cũ đọc danh mục Kho, giữ để đối chiếu.
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id, trans.code, header.type, trans.refId, trans.refCode, trans.refHeaderCode,
                trans.prdOrdId, trans.prdOrdCode,
                trans.invHeaderId, trans.lotId, lot.code, COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId, it.code, it.unit, it.shelfLife,
                COALESCE(trans.pricingMethod, it.pricingMethod), header.transCode, header.transType, header.transaction, header.transDate,
                trans.siteId, site.code, trans.warehouseId, warehouse.code,
                trans.credit, trans.debit, trans.coaId,trans.sobId,
                trans.locationId, location.code, trans.locationPath, trans.locationType, trans.quantity,
                trans.unit, trans.itemPackagingId, trans.packagingCode, trans.packagingBarcode,
                trans.packagingSelectionSource, COALESCE(trans.standardCost, it.standardCost), trans.unitCost, trans.totalAmount,
                trans.state, trans.description, header.status,
                trans.companyId, trans.createDate, trans.createBy, trans.modifiedDate,
                trans.updateBy, trans.version, trans.status,
                trans.manufacturedAt, trans.expiredAt, trans.data
            )
            FROM InvTransaction trans
                LEFT JOIN Item it ON it.id = trans.itemId AND it.companyId = trans.companyId
                LEFT JOIN InvHeader header ON header.id = trans.invHeaderId AND header.companyId = trans.companyId
                INNER JOIN Site site ON site.id = trans.siteId
                INNER JOIN Warehouse warehouse ON warehouse.id = trans.warehouseId
                LEFT JOIN WarehouseLocation location ON location.id = trans.locationId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND (:stock IS NULL OR it.status = 1)
              AND trans.invHeaderId IN :headerIds
              AND (:stock IS NULL OR (it.stock IS NOT NULL AND it.stock = :stock))
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> findWithUnwrittenHeaders(
            @Param("cid") Long companyId,
            @Param("headerIds") Set<Long> headerIds,
            @Param("stock") Boolean stock);
     */
    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.InvTransactionDTO(
                trans.id,
                trans.code,
                header.type,
                trans.refId,
                trans.refCode,
                trans.refHeaderCode,
                trans.prdOrdId,
                trans.prdOrdCode,
                trans.invHeaderId,
                trans.lotId,
                lot.code,
                COALESCE(trans.useManualLot, false),
                trans.selectedLotCatalogId,
                trans.itemId,
                trans.unitBase,
                trans.pricingMethod,
                header.transCode,
                header.transType,
                header.transaction,
                header.transDate,
                trans.siteId,
                trans.warehouseId,
                trans.credit,
                trans.debit,
                trans.coaId,
                trans.sobId,
                trans.locationId,
                trans.locationPath,
                trans.locationType,
                trans.quantity,
                trans.unit,
                trans.itemPackagingId,
                trans.packagingCode,
                trans.packagingBarcode,
                trans.packagingSelectionSource,
                trans.standardCost,
                trans.unitCost,
                trans.totalAmount,
                trans.state,
                trans.description,
                header.status,
                trans.companyId,
                trans.createDate,
                trans.createBy,
                trans.modifiedDate,
                trans.updateBy,
                trans.version,
                trans.status,
                trans.manufacturedAt,
                trans.expiredAt,
                trans.data
            )
            FROM InvTransaction trans
                LEFT JOIN InvHeader header ON header.id = trans.invHeaderId AND header.companyId = trans.companyId
                LEFT JOIN LotMaster lot ON lot.id = trans.lotId
            WHERE trans.companyId = :cid
              AND trans.invHeaderId IN :headerIds
            ORDER BY trans.createDate DESC
            """)
    Stream<InvTransactionDTO> findWithUnwrittenHeaders(
            @Param("cid") Long companyId,
            @Param("headerIds") Set<Long> headerIds);

    @Query("""
            SELECT DISTINCT transaction.itemId
            FROM InvTransaction transaction
            WHERE transaction.companyId = :companyId
              AND transaction.invHeaderId = :headerId
            """)
    Set<Long> findItemIdsByHeader(@Param("companyId") Long companyId, @Param("headerId") Long headerId);
}
