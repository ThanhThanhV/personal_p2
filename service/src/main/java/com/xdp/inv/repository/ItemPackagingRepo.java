package com.xdp.inv.repository;

import com.xdp.inv.model.ItemPackaging;
import com.xdp.lib.repo.BaseRepo;
import com.xdp.md.sdk.dto.ItemPackagingDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public interface ItemPackagingRepo extends BaseRepo<ItemPackaging, Long> {

    Optional<ItemPackaging> findByCompanyIdAndId(Long companyId, Long id);

    Optional<ItemPackaging> findByCompanyIdAndCodeIgnoreCase(Long companyId, String code);

    Optional<ItemPackaging> findByCompanyIdAndBarcodeAndStatus(Long companyId, String barcode, Integer status);

    List<ItemPackaging> findByCompanyIdAndIdIn(Long companyId, Set<Long> ids);

    List<ItemPackaging> findByCompanyIdAndBarcodeInAndStatus(Long companyId, Set<String> barcodes, Integer status);

    boolean existsByCompanyIdAndCodeIgnoreCaseAndIdNot(Long companyId, String code, Long excludedId);

    boolean existsByCompanyIdAndBarcodeAndIdNot(Long companyId, String barcode, Long excludedId);

    List<ItemPackaging> findByCompanyIdAndItemIdAndStatusOrderByPackagingTypeAsc(
            Long companyId, Long itemId, Integer status);

    List<ItemPackaging> findByCompanyIdAndItemId(Long companyId, Long itemId);

    List<ItemPackaging> findByCompanyIdAndItemIdAndUomIgnoreCaseAndStatus(
            Long companyId,
            Long itemId,
            String uom,
            Integer status
    );

    List<ItemPackaging> findByCompanyIdAndCodeIn(Long companyId, Set<String> codes);

    List<ItemPackaging> findByCompanyIdAndBarcodeIn(Long companyId, Set<String> barcodes);

    List<ItemPackaging> findByCompanyIdAndItemIdIn(Long companyId, Set<Long> itemIds);

    @Query("""
            SELECT NEW com.xdp.md.sdk.dto.ItemPackagingDTO(
                p.id, p.code, p.itemId, i.code, p.uom, p.packagingType, p.barcode,
                p.barcodeSource, p.barcodeType,
                p.length, p.width, p.height, p.dimensionUom, p.netWeight,
                p.grossWeight, p.weightUom, p.defaultReceiving, p.defaultPicking,
                p.defaultShipping, p.companyId, p.createDate, p.createBy,
                p.modifiedDate, p.updateBy, p.version, p.status)
            FROM ItemPackaging p
            INNER JOIN Item i ON i.id = p.itemId
            WHERE p.companyId = :companyId
              AND (:keyword IS NULL OR :keyword = '' OR
                   UPPER(p.code) LIKE UPPER(CONCAT('%', :keyword, '%')) OR
                   UPPER(i.code) LIKE UPPER(CONCAT('%', :keyword, '%')) OR
                   UPPER(p.uom) LIKE UPPER(CONCAT('%', :keyword, '%')) OR
                   p.barcode LIKE CONCAT('%', :keyword, '%'))
              AND (:itemCode IS NULL OR UPPER(i.code) = UPPER(:itemCode))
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
