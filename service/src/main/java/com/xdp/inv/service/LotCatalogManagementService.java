package com.xdp.inv.service;

import com.xdp.inv.dto.request.LotCatalogRequest;
import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.dto.response.LotCatalogResponse;
import com.xdp.inv.dto.search.LotCatalogSearch;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Quản trị danh mục mã lô thủ công độc lập.
 *
 * <p>Mỗi mã duy nhất trong company, có hiệu lực theo khoảng thời gian nửa mở
 * {@code [validFrom, validTo)}. Nhiều mã khác nhau được phép trùng thời gian.
 * Binding không được cấu hình tại đây mà chỉ được hệ thống tạo khi duyệt GR.</p>
 */
@Service
@RequiredArgsConstructor
public class LotCatalogManagementService {

    private final LotCatalogRepo catalogRepo;
    private final LotBindingRepo bindingRepo;
    private final MdInventoryCatalog mdCatalog;
    private final RedisLockService locks;
    private final EntityManager entityManager;

    /**
     * Tạo trực tiếp một mã lô; mặc định hoạt động.
     */
    @Transactional
    public LotCatalogResponse create(RequestContext context, LotCatalogRequest request) {
        validateTimes(request);
        String normalizedCode = validateAndNormalizeCode(request.getCode());
        ensureUnique(context, normalizedCode, -1L);
        int status = normalizeStatus(request.getStatus(), Constants.ENTITY_ACTIVE);
        Instant now = now(context);
        LotCatalog entity = LotCatalog.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(normalizedCode)
                .normalizedCode(normalizedCode)
                .name(trimToNull(request.getName()))
                .description(trimToNull(request.getDescription()))
                .validFrom(request.getValidFrom())
                .validTo(request.getValidTo())
                .manufacturedAt(request.getManufacturedAt())
                .expiredAt(request.getExpiredAt())
                .status(status)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(now)
                .modifiedDate(now)
                .build();
        return LotCatalogResponse.from(saveWithDuplicateCodeMapping(entity));
    }

    /**
     * Cập nhật catalog. Sau lần sử dụng đầu tiên chỉ cho sửa tên, mô tả và
     * chuyển trạng thái; không đổi code hay các timestamp định danh lô.
     */
    @Transactional
    public LotCatalogResponse update(RequestContext context, Long id, LotCatalogRequest request) {
        locks.acquireItemLocksUntilTransactionCompletion(List.of(RedisLockService.LockKeyBuilder.lotCatalog(
                context.getCompanyId(), id)));
        LotCatalog entity = getEntity(context, id);
        entityManager.refresh(entity);
        validateTimes(request);
        String normalizedCode = validateAndNormalizeCode(request.getCode());
        ensureUnique(context, normalizedCode, id);
        int status = normalizeStatus(request.getStatus(), entity.getStatus());
        boolean used = bindingRepo.existsByCompanyIdAndLotCatalogId(context.getCompanyId(), id);
        if (used && identityChanged(entity, request, normalizedCode)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_catalog_used_identity_immutable);
        }
        entity.setCode(normalizedCode);
        entity.setNormalizedCode(normalizedCode);
        entity.setName(trimToNull(request.getName()));
        entity.setDescription(trimToNull(request.getDescription()));
        entity.setValidFrom(request.getValidFrom());
        entity.setValidTo(request.getValidTo());
        entity.setManufacturedAt(request.getManufacturedAt());
        entity.setExpiredAt(request.getExpiredAt());
        entity.setStatus(status);
        entity.setUpdateBy(context.getRequester());
        entity.setModifiedDate(now(context));
        return LotCatalogResponse.from(saveWithDuplicateCodeMapping(entity));
    }

    @Transactional(readOnly = true)
    public LotCatalogResponse get(RequestContext context, Long id) {
        return LotCatalogResponse.from(getEntity(context, id));
    }

    @Transactional(readOnly = true)
    public Page<LotCatalogResponse> search(RequestContext context, LotCatalogSearch search,
                                           Pageable pageable) {
        LotCatalogSearch criteria = search == null ? new LotCatalogSearch() : search;
        return search(context, criteria.getKeyword(), criteria.getStatus(),
                criteria.getStatuses(), pageable);
    }

    /**
     * Tương thích endpoint GET cũ; bộ lọc mới đi qua {@link LotCatalogSearch}.
     */
    @Transactional(readOnly = true)
    public Page<LotCatalogResponse> search(RequestContext context, String keyword,
                                           Integer status, List<Integer> statuses,
                                           Pageable pageable) {
        List<Integer> normalizedStatuses = mergeStatuses(status, statuses);
        boolean filterStatuses = !normalizedStatuses.isEmpty();
        String normalizedKeyword = trimToNull(keyword);
        boolean filterKeyword = normalizedKeyword != null;
        normalizedKeyword = filterKeyword ? normalizedKeyword.toUpperCase(Locale.ROOT) : "";
        return catalogRepo.search(context.getCompanyId(), filterKeyword, normalizedKeyword,
                        filterStatuses, filterStatuses ? normalizedStatuses : List.of(-1), pageable)
                .map(LotCatalogResponse::from);
    }

    /**
     * Danh sách duy nhất UI được phép dùng cho combobox lô thủ công của GR.
     */
    @Transactional(readOnly = true)
    public List<EligibleLotCatalogResponse> eligible(RequestContext context, Long itemId, Long siteId,
                                                     Long warehouseId, Long locationId,
                                                     Instant businessTime) {
        if (itemId == null || siteId == null || warehouseId == null || businessTime == null) {
            invalid();
        }
        // Item/kho/vị trí là danh mục MD; chỉ mã lô và binding còn do Inventory quản lý.
        ItemDTO item = Optional.ofNullable(mdCatalog.itemsByIds(context, Set.of(itemId)).get(itemId))
                .filter(value -> Objects.equals(value.getStatus(), Constants.ENTITY_ACTIVE))
                .orElseThrow(() -> new EntityNotFoundException(ItemDTO.class, itemId));
        if (!Boolean.TRUE.equals(item.getUseManualLot())) {
            return List.of();
        }
        WarehouseDTO warehouse = Optional.ofNullable(mdCatalog.warehousesByIds(context, Set.of(warehouseId)).get(warehouseId))
                .filter(value -> Objects.equals(value.getStatus(), Constants.ENTITY_ACTIVE))
                .filter(value -> Objects.equals(value.getSiteId(), siteId))
                .orElseThrow(LotCatalogManagementService::notEligible);
        if (locationId != null) {
            Optional.ofNullable(mdCatalog.locationsByIds(context, Set.of(locationId)).get(locationId))
                    .filter(value -> Objects.equals(value.getStatus(), Constants.ENTITY_ACTIVE))
                    .filter(value -> Objects.equals(value.getWarehouseId(), warehouse.getId()))
                    .orElseThrow(LotCatalogManagementService::notEligible);
        }
        return catalogRepo.findEligible(
                context.getCompanyId(), itemId, siteId, warehouseId, locationId, businessTime);
    }

    private LotCatalog getEntity(RequestContext context, Long id) {
        return catalogRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(LotCatalog.class, id));
    }

    private void ensureUnique(RequestContext context, String code, Long excludedId) {
        if (catalogRepo.existsByCompanyIdAndNormalizedCodeAndIdNot(
                context.getCompanyId(), code, excludedId)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_catalog_duplicate_code);
        }
    }

    /**
     * Pre-check cho thông báo sớm; unique index và flush là hàng rào cuối khi hai request
     * cùng tạo/đổi sang một code trong cùng company.
     */
    private LotCatalog saveWithDuplicateCodeMapping(LotCatalog entity) {
        try {
            return catalogRepo.saveAndFlush(entity);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_catalog_duplicate_code);
        }
    }

    private static void validateTimes(LotCatalogRequest request) {
        if (request.getValidFrom() == null || request.getValidTo() == null
                || !request.getValidFrom().isBefore(request.getValidTo())) {
            invalid();
        }
        if (request.getManufacturedAt() != null && request.getExpiredAt() != null
                && request.getManufacturedAt().isAfter(request.getExpiredAt())) {
            invalid();
        }
    }

    private static boolean identityChanged(LotCatalog entity, LotCatalogRequest request, String normalizedCode) {
        return !Objects.equals(entity.getCode(), normalizedCode)
                || !Objects.equals(entity.getNormalizedCode(), normalizedCode)
                || !Objects.equals(entity.getValidFrom(), request.getValidFrom())
                || !Objects.equals(entity.getValidTo(), request.getValidTo())
                || !Objects.equals(entity.getManufacturedAt(), request.getManufacturedAt())
                || !Objects.equals(entity.getExpiredAt(), request.getExpiredAt());
    }

    private static List<Integer> mergeStatuses(Integer status, List<Integer> statuses) {
        LinkedHashSet<Integer> result = new LinkedHashSet<>();
        if (status != null) {
            result.add(status);
        }
        if (statuses != null) {
            statuses.stream().filter(Objects::nonNull).forEach(result::add);
        }
        if (result.stream().anyMatch(value -> value != 0 && value != 1)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_catalog_invalid_status_filter);
        }
        return new ArrayList<>(result);
    }

    private static int normalizeStatus(Integer value, Integer defaultValue) {
        int normalized = value == null ? defaultValue : value;
        if (normalized != Constants.ENTITY_ACTIVE && normalized != Constants.ENTITY_INACTIVE) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_catalog_invalid_status_filter);
        }
        return normalized;
    }

    private static String validateAndNormalizeCode(String value) {
        return CodeValidator.normalizeCode(CodeValidator.validateAndNormalize(value));
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Instant now(RequestContext context) {
        return context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
    }

    private static void invalid() {
        throw new BusinessException(ApplicationConstants.ValidationCode.lot_catalog_invalid_period);
    }

    private static BusinessException notEligible() {
        return new BusinessException(
                ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible);
    }
}
