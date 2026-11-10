package com.xdp.inv.repository;

import com.xdp.inv.handler.cancel_document.process.CancellationBlockingMovement;
import com.xdp.inv.model.InvHeader;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Set;

/** Query read-only dành riêng cho hàng rào phụ thuộc của cancel_document V2. */
public interface CancellationDependencyRepo extends Repository<InvHeader, Long> {

    /**
     * Tìm TRANSFER/ADJ được ghi sau chứng từ GI nguồn trên cùng item-site.
     * Dùng create_date/id để nhận diện cả giao dịch backdate được ghi sau.
     */
    /**
    @Query(value = """
            WITH source_headers AS (
                SELECT h.id,h.code,h.create_date
                FROM scm_inv_service.inv_header h
                WHERE h.company_id=:companyId
                  AND h.code IN (:sourceCodes)
                  AND h.transaction='GI'
            ), source_item_sites AS (
                SELECT DISTINCT source.id source_header_id,
                       source.create_date source_create_date,
                       item_site.id item_site_id
                FROM source_headers source
                JOIN scm_inv_service.inv_transaction tx
                  ON tx.company_id=:companyId AND tx.inv_header_id=source.id
                JOIN scm_inv_service.item_site item_site
                  ON item_site.company_id=tx.company_id
                 AND item_site.item_id=tx.item_id
                 AND item_site.site_id=tx.site_id
                 AND LOWER(item_site.unit)=LOWER(tx.unit)
            )
            SELECT DISTINCT ON (blocking_header.id,source_item_sites.item_site_id)
                   blocking_header.id AS "headerId",
                   blocking_header.code AS "headerCode",
                   blocking_header.transaction AS "transactionType",
                   blocking_header.trans_type AS "transType",
                   blocking_header.trans_date AS "transDate",
                   item.code AS "itemCode",
                   site.code AS "siteCode"
            FROM source_item_sites
            JOIN scm_inv_service.item_site_history history
              ON history.company_id=:companyId
             AND history.item_site_id=source_item_sites.item_site_id
             AND history.status=1
             AND (history.create_date>source_item_sites.source_create_date
                  OR (history.create_date=source_item_sites.source_create_date
                      AND history.inv_header_id>source_item_sites.source_header_id))
            JOIN scm_inv_service.inv_header blocking_header
              ON blocking_header.company_id=history.company_id
             AND blocking_header.id=history.inv_header_id
            JOIN scm_inv_service.item_site item_site
              ON item_site.company_id=history.company_id
             AND item_site.id=history.item_site_id
            LEFT JOIN scm_inv_service.item item
              ON item.company_id=item_site.company_id AND item.id=item_site.item_id
            LEFT JOIN scm_inv_service.site site
              ON site.company_id=item_site.company_id AND site.id=item_site.site_id
            WHERE blocking_header.status=1
              AND COALESCE(blocking_header.canceled,FALSE)=FALSE
              AND COALESCE(blocking_header.ref_type,'')<>'DOCUMENT-CANCEL'
              AND blocking_header.transaction IN ('TRANSFER','ADJ-IN','ADJ-OUT')
              AND blocking_header.id<>source_item_sites.source_header_id
            ORDER BY blocking_header.id,source_item_sites.item_site_id,
                     history.create_date,history.id
            LIMIT 100
            """, nativeQuery = true)
    List<CancellationBlockingMovement> findUnsafeGiDownstreamMovements(
            @Param("companyId") Long companyId,
            @Param("sourceCodes") Set<String> sourceCodes
    );
    */

    @Query(value = """
            WITH source_headers AS (
                SELECT h.id, h.code, h.create_date
                FROM scm_inv_service.inv_header h
                WHERE h.company_id = :companyId
                  AND h.code IN (:sourceCodes)
                  AND h.transaction = 'GI'
            ), source_item_sites AS (
                SELECT DISTINCT source.id source_header_id,
                       source.create_date source_create_date,
                       item_site.id item_site_id
                FROM source_headers source
                JOIN scm_inv_service.inv_transaction tx
                  ON tx.company_id = :companyId AND tx.inv_header_id = source.id
                JOIN scm_inv_service.item_site item_site
                  ON item_site.company_id = tx.company_id
                 AND item_site.item_id = tx.item_id
                 AND item_site.site_id = tx.site_id
                 AND LOWER(item_site.unit) = LOWER(tx.unit)
            )
            SELECT DISTINCT ON (blocking_header.id, source_item_sites.item_site_id)
                   blocking_header.id AS "headerId",
                   blocking_header.code AS "headerCode",
                   blocking_header.transaction AS "transactionType",
                   blocking_header.trans_type AS "transType",
                   blocking_header.trans_date AS "transDate",
                   item_site.item_id AS "itemId",
                   item_site.site_id AS "siteId"
            FROM source_item_sites
            JOIN scm_inv_service.item_site_history history
              ON history.company_id = :companyId
             AND history.item_site_id = source_item_sites.item_site_id
             AND history.status = 1
             AND (history.create_date > source_item_sites.source_create_date
                  OR (history.create_date = source_item_sites.source_create_date
                      AND history.inv_header_id > source_item_sites.source_header_id))
            JOIN scm_inv_service.inv_header blocking_header
              ON blocking_header.company_id = history.company_id
             AND blocking_header.id = history.inv_header_id
            JOIN scm_inv_service.item_site item_site
              ON item_site.company_id = history.company_id
             AND item_site.id = history.item_site_id
            WHERE blocking_header.status = 1
              AND COALESCE(blocking_header.canceled, FALSE) = FALSE
              AND COALESCE(blocking_header.ref_type, '') <> 'DOCUMENT-CANCEL'
              AND blocking_header.transaction IN ('TRANSFER', 'ADJ-IN', 'ADJ-OUT')
              AND blocking_header.id <> source_item_sites.source_header_id
            ORDER BY blocking_header.id, source_item_sites.item_site_id,
                     history.create_date, history.id
            LIMIT 100
            """, nativeQuery = true)
    List<CancellationBlockingMovement> findUnsafeGiDownstreamMovements(
            @Param("companyId") Long companyId,
            @Param("sourceCodes") Set<String> sourceCodes
    );
}
