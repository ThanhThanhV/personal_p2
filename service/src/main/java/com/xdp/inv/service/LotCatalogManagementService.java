package com.xdp.inv.service;

import com.xdp.inv.dto.request.LotCatalogRequest;
import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.dto.response.LotCatalogResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotBindingRepo;
import com.xdp.inv.repository.LotCatalogRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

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

    private static final String DRAFT = ApplicationConstants.LotCatalogState.DRAFT.name();
    private static final String ACTIVE = ApplicationConstants.LotCatalogState.ACTIVE.name();
    private static final String CLOSED = ApplicationConstants.LotCatalogState.CLOSED.name();
    private static final String INACTIVE = ApplicationConstants.LotCatalogState.INACTIVE.name();

    private final LotCatalogRepo catalogRepo;
    private final LotBindingRepo bindingRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo locationRepo;

    /** Tạo trực tiếp một mã lô; mặc định ở DRAFT. */
    @Transactional
    public LotCatalogResponse create(RequestContext context, LotCatalogRequest request) {
        validateTimes(request);
        String normalizedCode = normalizeCode(request.getCode());
        ensureUnique(context, normalizedCode, -1L);
        String state = normalizeState(request.getState(), DRAFT);
        if (!Set.of(DRAFT, ACTIVE).contains(state)) {
            invalidStateTransition();
        }
        Instant now = now(context);
        LotCatalog entity = LotCatalog.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(requireText(request.getCode()))
                .normalizedCode(normalizedCode)
                .name(trimToNull(request.getName()))
                .description(trimToNull(request.getDescription()))
                .validFrom(request.getValidFrom())
                .validTo(request.getValidTo())
                .manufacturedAt(request.getManufacturedAt())
                .expiredAt(request.getExpiredAt())
                .state(state)
                .status(Constants.ENTITY_ACTIVE)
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
        LotCatalog entity = getEntity(context, id);
        validateTimes(request);
        String normalizedCode = normalizeCode(request.getCode());
        ensureUnique(context, normalizedCode, id);
        String nextState = normalizeState(request.getState(), entity.getState());
        validateTransition(entity.getState(), nextState);
        boolean used = bindingRepo.existsByCompanyIdAndLotCatalogId(context.getCompanyId(), id);
        if (used && identityChanged(entity, request, normalizedCode)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_catalog_used_identity_immutable);
        }
        entity.setCode(requireText(request.getCode()));
        entity.setNormalizedCode(normalizedCode);
        entity.setName(trimToNull(request.getName()));
        entity.setDescription(trimToNull(request.getDescription()));
        entity.setValidFrom(request.getValidFrom());
        entity.setValidTo(request.getValidTo());
        entity.setManufacturedAt(request.getManufacturedAt());
        entity.setExpiredAt(request.getExpiredAt());
        entity.setState(nextState);
        entity.setUpdateBy(context.getRequester());
        entity.setModifiedDate(now(context));
        return LotCatalogResponse.from(saveWithDuplicateCodeMapping(entity));
    }

    @Transactional(readOnly = true)
    public LotCatalogResponse get(RequestContext context, Long id) {
        return LotCatalogResponse.from(getEntity(context, id));
    }

    @Transactional(readOnly = true)
    public Page<LotCatalogResponse> search(RequestContext context, String keyword, String state,
                                           List<String> states, Integer status, List<Integer> statuses,
                                           Pageable pageable) {
        List<String> normalizedStates = mergeStates(state, states);
        List<Integer> normalizedStatuses = mergeStatuses(status, statuses);
        boolean filterStates = !normalizedStates.isEmpty();
        boolean filterStatuses = !normalizedStatuses.isEmpty();
        return catalogRepo.search(context.getCompanyId(), trimToNull(keyword),
                filterStates, filterStates ? normalizedStates : List.of("#"),
                filterStatuses, filterStatuses ? normalizedStatuses : List.of(-1), pageable)
                .map(LotCatalogResponse::from);
    }

    /** Danh sách duy nhất UI được phép dùng cho combobox lô thủ công của GR. */
    @Transactional(readOnly = true)
    public List<EligibleLotCatalogResponse> eligible(RequestContext context, Long itemId, Long siteId,
                                                      Long warehouseId, Long locationId,
                                                      Instant businessTime) {
        if (itemId == null || siteId == null || warehouseId == null || businessTime == null) {
            invalid();
        }
        Item item = itemRepo.findByCompanyIdAndId(context.getCompanyId(), itemId)
                .filter(value -> Objects.equals(value.getStatus(), Constants.ENTITY_ACTIVE))
                .orElseThrow(() -> new EntityNotFoundException(Item.class, itemId));
        if (!Boolean.TRUE.equals(item.getUseManualLot())) {
            return List.of();
        }
        var warehouse = warehouseRepo.findByCompanyIdAndId(context.getCompanyId(), warehouseId)
                .filter(value -> Objects.equals(value.getStatus(), Constants.ENTITY_ACTIVE))
                .filter(value -> Objects.equals(value.getSiteId(), siteId))
                .orElseThrow(LotCatalogManagementService::notEligible);
        if (locationId != null) {
            locationRepo.findByCompanyIdAndId(context.getCompanyId(), locationId)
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
        return !Objects.equals(entity.getCode(), requireText(request.getCode()))
                || !Objects.equals(entity.getNormalizedCode(), normalizedCode)
                || !Objects.equals(entity.getValidFrom(), request.getValidFrom())
                || !Objects.equals(entity.getValidTo(), request.getValidTo())
                || !Objects.equals(entity.getManufacturedAt(), request.getManufacturedAt())
                || !Objects.equals(entity.getExpiredAt(), request.getExpiredAt());
    }

    static void validateTransition(String current, String next) {
        if (Objects.equals(current, next)) return;
        boolean valid = (DRAFT.equals(current) && Set.of(ACTIVE, INACTIVE).contains(next))
                || (ACTIVE.equals(current) && Set.of(CLOSED, INACTIVE).contains(next));
        if (!valid) invalidStateTransition();
    }

    private static String normalizeState(String value, String defaultValue) {
        String normalized = trimToNull(value);
        if (normalized == null) return defaultValue;
        normalized = normalized.toUpperCase(Locale.ROOT);
        try {
            return ApplicationConstants.LotCatalogState.valueOf(normalized).name();
        } catch (IllegalArgumentException exception) {
            invalidStateTransition();
            return null;
        }
    }

    private static List<String> mergeStates(String state, List<String> states) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (trimToNull(state) != null) {
            result.add(normalizeState(state, null));
        }
        if (states != null) {
            states.stream()
                    .filter(value -> trimToNull(value) != null)
                    .map(value -> normalizeState(value, null))
                    .forEach(result::add);
        }
        return new ArrayList<>(result);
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

    private static String normalizeCode(String value) {
        return requireText(value).toUpperCase(Locale.ROOT);
    }

    private static String requireText(String value) {
        String result = trimToNull(value);
        if (result == null) invalid();
        return result;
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

    private static void invalidStateTransition() {
        throw new BusinessException(
                ApplicationConstants.ValidationCode.lot_catalog_invalid_state_transition);
    }

    private static BusinessException notEligible() {
        return new BusinessException(
                ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible);
    }
}
