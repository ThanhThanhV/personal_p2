package com.xdp.inv.repository;

import com.xdp.inv.model.ItemPackaging;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.scm_inv.sdk.dto.ItemPackagingDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ItemPackagingRepo extends BaseRepo<ItemPackaging, Long> {

    Optional<ItemPackaging> findByCompanyIdAndId(Long companyId, Long id);

    Optional<ItemPackaging> findByCompanyIdAndCodeIgnoreCase(Long companyId, String code);

    Optional<ItemPackaging> findByCompanyIdAndBarcodeAndStatus(Long companyId, String barcode, Integer status);

    List<ItemPackaging> findByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<ItemPackaging> findByCompanyIdAndBarcodeInAndStatus(Long companyId, Set<String> barcodes, Integer status);

    boolean existsByCompanyIdAndCodeIgnoreCaseAndIdNot(Long companyId, String code, Long excludedId);

    boolean existsByCompanyIdAndBarcodeAndIdNot(Long companyId, String barcode, Long excludedId);

    List<ItemPackaging> findByCompanyIdAndItemCodeIgnoreCaseAndStatusOrderByPackagingTypeAsc(
            Long companyId, String itemCode, Integer status);

    List<ItemPackaging> findByCompanyIdAndItemCodeIgnoreCase(Long companyId, String itemCode);

    List<ItemPackaging> findByCompanyIdAndItemCodeIgnoreCaseAndUomIgnoreCaseAndStatus(
            Long companyId,
            String itemCode,
            String uom,
            Integer status
    );

    List<ItemPackaging> findByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    List<ItemPackaging> findByCompanyIdAndBarcodeIn(Long companyId, Set<String> barcodes);

    List<ItemPackaging> findByCompanyIdAndItemCodeIn(Long companyId, Set<String> itemCodes);

    @Query("""
            SELECT NEW com.xdp.scm_inv.sdk.dto.ItemPackagingDTO(
                p.id, p.code, p.itemCode, p.uom, p.packagingType, p.barcode,
                p.barcodeSource, p.barcodeType,
                p.length, p.width, p.height, p.dimensionUom, p.netWeight,
                p.grossWeight, p.weightUom, p.defaultReceiving, p.defaultPicking,
                p.defaultShipping, p.companyId, p.createDate, p.createBy,
                p.modifiedDate, p.updateBy, p.version, p.status)
            FROM ItemPackaging p
            WHERE p.companyId = :companyId
              AND (:keyword IS NULL OR :keyword = '' OR
                   UPPER(p.code) LIKE UPPER(CONCAT('%', :keyword, '%')) OR
                   UPPER(p.itemCode) LIKE UPPER(CONCAT('%', :keyword, '%')) OR
                   UPPER(p.uom) LIKE UPPER(CONCAT('%', :keyword, '%')) OR
                   p.barcode LIKE CONCAT('%', :keyword, '%'))
              AND (:itemCode IS NULL OR UPPER(p.itemCode) = UPPER(:itemCode))
              AND (:uom IS NULL OR UPPER(p.uom) = UPPER(:uom))
              AND (:packagingType IS NULL OR UPPER(p.packagingType) = UPPER(:packagingType))
              AND (:status IS NULL OR p.status = :status)
            """)
    Page<ItemPackagingDTO> search(@Param("companyId") Long companyId,
                                  @Param("keyword") String keyword,
                                  @Param("itemCode") String itemCode,
                                  @Param("uom") String uom,
                                  @Param("packagingType") String packagingType,
                                  @Param("status") Integer status,
                                  Pageable pageable);
}
