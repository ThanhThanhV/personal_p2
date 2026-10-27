package com.xdp.inv.service;

import com.xdp.inv.dto.request.LotExpiryAmendmentRequest;
import com.xdp.inv.dto.response.LotExpiryAmendmentResponse;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.LotHistory;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotCatalogRepo;
import com.xdp.inv.repository.LotHistoryRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Điều chỉnh hạn sử dụng sau GR mà không sửa trực tiếp một phía Catalog hoặc LotMaster.
 */
@Service
@RequiredArgsConstructor
public class LotExpiryAmendmentService {

    private final LotCatalogRepo catalogRepo;
    private final LotMasterRepo lotMasterRepo;
    private final LotHistoryRepo lotHistoryRepo;
    private final RedisLockService redisLockService;
    private final EntityManager entityManager;

    @Transactional
    public LotExpiryAmendmentResponse amend(RequestContext context, Long catalogId,
                                            LotExpiryAmendmentRequest request) {
        LotCatalog initialCatalog = catalog(context, catalogId);
        LotMaster initialLot = lotMasterRepo.findByCompanyIdAndLotCatalogId(
                        context.getCompanyId(), initialCatalog.getId())
                .orElseThrow(LotExpiryAmendmentService::requiresUsedLot);

        redisLockService.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.lotCatalog(context.getCompanyId(), catalogId),
                RedisLockService.LockKeyBuilder.lot(context.getCompanyId(), initialLot.getId())
        ));

        return amendLocked(context, catalogId, initialLot.getId(), request);
    }

    /**
     * Điểm vào dành cho màn hình LotMaster. Chỉ lô MANUAL có liên kết Catalog mới được điều chỉnh;
     * lô AUTO/legacy không có Catalog bị từ chối vì không thể bảo đảm đồng nhất hai nguồn dữ liệu.
     */
    @Transactional
    public LotExpiryAmendmentResponse amendByLotId(RequestContext context, Long lotId,
                                                   LotExpiryAmendmentRequest request) {
        LotMaster initialLot = lot(context, lotId);
        if (initialLot.getLotCatalogId() == null) {
            throw requiresUsedLot();
        }
        Long catalogId = initialLot.getLotCatalogId();
        catalog(context, catalogId);

        redisLockService.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.lotCatalog(context.getCompanyId(), catalogId),
                RedisLockService.LockKeyBuilder.lot(context.getCompanyId(), lotId)
        ));

        return amendLocked(context, catalogId, lotId, request);
    }

    /**
     * Đọc lại cả hai bản ghi sau khi đã lấy lock và thực hiện một logic cập nhật duy nhất.
     */
    private LotExpiryAmendmentResponse amendLocked(RequestContext context, Long catalogId, Long lotId,
                                                   LotExpiryAmendmentRequest request) {
        LotCatalog catalog = catalog(context, catalogId);
        LotMaster lot = lot(context, lotId);
        entityManager.refresh(catalog);
        entityManager.refresh(lot);
        if (!catalogId.equals(lot.getLotCatalogId())) {
            throw requiresUsedLot();
        }
        validate(catalog, lot, request);

        Instant now = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        Instant oldCatalogExpiry = catalog.getExpiredAt();
        Instant oldLotExpiry = lot.getExpiredDate();
        String reason = request.reason().trim();

        catalog.setExpiredAt(request.expiredAt());
        catalog.setUpdateBy(context.getRequester());
        catalog.setModifiedDate(now);
        lot.setExpiredDate(request.expiredAt());
        lot.setUpdateBy(context.getRequester());
        lot.setModifiedDate(now);

        catalogRepo.save(catalog);
        lotMasterRepo.save(lot);
        lotHistoryRepo.save(history(context, catalog, lot, oldCatalogExpiry, oldLotExpiry,
                request.expiredAt(), reason, now));

        return new LotExpiryAmendmentResponse(catalogId, lot.getId(), oldCatalogExpiry, oldLotExpiry,
                request.expiredAt(), reason, now, context.getRequester());
    }

    private LotCatalog catalog(RequestContext context, Long id) {
        return catalogRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(LotCatalog.class, id));
    }

    private LotMaster lot(RequestContext context, Long id) {
        return lotMasterRepo.getById(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(LotMaster.class, id));
    }

    private static void validate(LotCatalog catalog, LotMaster lot, LotExpiryAmendmentRequest request) {
        if (request == null || request.expiredAt() == null || request.reason() == null
                || request.reason().isBlank()
                || (catalog.getManufacturedAt() != null
                && request.expiredAt().isBefore(catalog.getManufacturedAt()))
                || (lot.getReceiverDate() != null
                && !request.expiredAt().isAfter(lot.getReceiverDate()))) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_catalog_invalid_expiry_amendment);
        }
    }

    private static LotHistory history(RequestContext context, LotCatalog catalog, LotMaster lot,
                                      Instant oldCatalogExpiry, Instant oldLotExpiry,
                                      Instant newExpiry, String reason, Instant now) {
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("catalogId", catalog.getId());
        change.put("oldCatalogExpiredAt",
                oldCatalogExpiry == null ? null : oldCatalogExpiry.toString());
        change.put("oldLotExpiredDate", oldLotExpiry == null ? null : oldLotExpiry.toString());
        change.put("newExpiredAt", newExpiry.toString());
        change.put("reason", reason);
        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .lotId(lot.getId())
                .itemId(lot.getItemId())
                .siteId(lot.getSiteId())
                .warehouseId(lot.getWarehouseId())
                .locationId(lot.getLocationId())
                .locationType(lot.getLocationType())
                .transDate(now)
                .action("EXPIRY_AMENDMENT")
                .command("UPDATE")
                .type("MASTER_DATA")
                .description(reason)
                .quantity(BigDecimal.ZERO)
                .available(lot.getAvailable())
                .unit(lot.getUnit())
                .unitCost(lot.getUnitCost())
                .totalAmount(lot.getTotalAmount())
                .parentType(LotMaster.class.getSimpleName())
                .parentId(lot.getId())
                .transactionRef("LOT_EXPIRY_AMENDMENT")
                .oldData(change)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(now)
                .modifiedDate(now)
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    private static BusinessException requiresUsedLot() {
        return new BusinessException(
                ApplicationConstants.ValidationCode.lot_catalog_expiry_amendment_requires_used_lot);
    }
}
