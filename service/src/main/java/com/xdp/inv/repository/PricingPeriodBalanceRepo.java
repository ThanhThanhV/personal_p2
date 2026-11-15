package com.xdp.inv.repository;

import com.xdp.inv.dto.filter.PricingBalanceFilter;
import com.xdp.inv.dto.response.PricingBalanceResponse;
import com.xdp.inv.model.PricingPeriodBalance;
import com.xdp.lib.repo.BaseRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;
import java.util.Optional;

@Repository
public interface PricingPeriodBalanceRepo extends BaseRepo<PricingPeriodBalance, Long> {

    List<PricingPeriodBalance> findByCompanyIdAndPeriod(Long companyId, String period);

    /**
     * Gia von binh quan thuc te 1 NVL cua ky o cap Cong ty (level=COMPANY) - dung cho 621 KH (MaterialCostingGateway).
     */
    Optional<PricingPeriodBalance> findFirstByCompanyIdAndItemIdAndPeriodAndLevel(
            Long companyId, Long itemId, String period, String level);

    List<PricingPeriodBalance> findByPricingConfigIdAndPeriodAndCompanyIdAndLevel(
            Long pricingConfigId,
            String period,
            Long companyId,
            String level
    );

    List<PricingPeriodBalance> findByPeriodAndCompanyIdAndLevel(
            String period,
            Long companyId,
            String level
    );

    /**
     * Giai đoạn 2: query cũ dùng danh mục Kho, giữ để đối chiếu.
     *
     * @Query(""" SELECT NEW com.xdp.inv.dto.response.PricingBalanceResponse(
     * pb.id,
     * pb.level,
     * pb.pricingConfigId,
     * pb.pricingMethod,
     * pb.period,
     * item.code,
     * CASE WHEN pb.siteId = 0 THEN '0' ELSE site.code END,
     * CASE WHEN pb.warehouseId = 0 THEN '0' ELSE warehouse.code END,
     * lot.code,
     * pb.unit,
     * pb.openingQty,
     * pb.openingAmount,
     * pb.receiptQty,
     * pb.receiptAmount,
     * pb.issueQty,
     * pb.issueAmount,
     * pb.averageCost,
     * pb.closingQty,
     * pb.closingAmount,
     * pb.transferInQty,
     * pb.transferInAmount,
     * pb.transferOutQty,
     * pb.transferOutAmount,
     * pb.adjustInQty,
     * pb.adjustInAmount,
     * pb.adjustOutQty,
     * pb.adjustOutAmount,
     * pb.itemId,
     * pb.siteId,
     * pb.warehouseId
     * )
     * FROM PricingPeriodBalance pb
     * JOIN Item item ON item.id = pb.itemId
     * LEFT JOIN Site site ON site.id = pb.siteId
     * LEFT JOIN Warehouse warehouse ON warehouse.id = pb.warehouseId
     * LEFT JOIN LotMaster lot ON lot.id = pb.lotId
     * WHERE pb.companyId = :companyId
     * AND pb.pricingRunId = :pricingRunId
     * AND (
     * COALESCE(:#{#filter.itemCode}, '') = ''
     * OR LOWER(item.code) LIKE CONCAT('%', LOWER(:#{#filter.itemCode}), '%')
     * )
     * AND (
     * :#{#filter.level} = '#'
     * OR pb.level = :#{#filter.level}
     * )
     * """)
     * Page<PricingBalanceResponse> findByPricingRunIdAndCompanyId(
     * @Param("pricingRunId") Long pricingRunId,
     * @Param("companyId") Long companyId,
     * @Param("filter") PricingBalanceFilter filter,
     * Pageable pageable);
     */
    @Query("""
            SELECT NEW com.xdp.inv.dto.response.PricingBalanceResponse(
                pb.id,
                pb.level,
                pb.pricingConfigId,
                pb.pricingMethod,
                pb.period,
                lot.code,
                pb.unit,
                pb.openingQty,
                pb.openingAmount,
                pb.receiptQty,
                pb.receiptAmount,
                pb.issueQty,
                pb.issueAmount,
                pb.averageCost,
                pb.closingQty,
                pb.closingAmount,
                pb.transferInQty,
                pb.transferInAmount,
                pb.transferOutQty,
                pb.transferOutAmount,
                pb.adjustInQty,
                pb.adjustInAmount,
                pb.adjustOutQty,
                pb.adjustOutAmount,
                pb.itemId,
                pb.siteId,
                pb.warehouseId
            )
            FROM PricingPeriodBalance pb
            LEFT JOIN LotMaster lot ON lot.id = pb.lotId
            WHERE pb.companyId = :companyId
              AND pb.pricingRunId = :pricingRunId
              AND (
                  -1L IN :itemIds OR pb.itemId IN :itemIds
              )
              AND (
                  :level = '#'
                  OR pb.level = :level
              )
            """)
    Page<PricingBalanceResponse> findByPricingRunIdAndCompanyId(
            @Param("pricingRunId") Long pricingRunId,
            @Param("companyId") Long companyId,
            @Param("level") String level,
            @Param("itemIds") Set<Long> itemIds,
            Pageable pageable);

    void deleteByPricingRunIdAndCompanyId(Long pricingRunId, Long companyId);

    @Query("""
            SELECT MAX(pb.pricingRunId)
            FROM PricingPeriodBalance pb
            WHERE pb.companyId = :companyId
              AND pb.period = (
                  SELECT MAX(p.period)
                  FROM PricingPeriodBalance p
                  WHERE p.companyId = :companyId
              )
            """)
    Optional<Long> findLatestPricingRunId(
            @Param("companyId") Long companyId
    );

    @Query("""
            SELECT NEW com.xdp.inv.dto.response.PricingBalanceResponse(
                pb.id,
                pb.itemId,
                pb.siteId,
                pb.warehouseId,
                pb.averageCost
            )
            FROM PricingPeriodBalance pb
            LEFT JOIN LotMaster lot ON lot.id = pb.lotId
            WHERE pb.companyId = :companyId
              AND pb.pricingRunId = :pricingRunId
              AND (
                  -1L IN :itemIds OR pb.itemId IN :itemIds
              )
              AND (
                  :level = '#'
                  OR pb.level = :level
              )
            """)
    List<PricingBalanceResponse> findListByPricingRunIdAndCompanyId(
            @Param("pricingRunId") Long pricingRunId,
            @Param("companyId") Long companyId,
            @Param("level") String level,
            @Param("itemIds") Set<Long> itemIds
    );
}
