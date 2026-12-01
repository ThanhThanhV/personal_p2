package com.xdp.inv.utils;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.BusinessState;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.*;
import java.util.Collection;
import java.time.Instant;

public class ValidateUtils {

    /** Chốt cuối kỳ tồn: không ngày đọc hiện tại; thiếu cuối kỳ dùng thời điểm request, khoảng phải tăng. */
    public static Instant availabilityToDate(Instant fromDate, Instant toDate, Instant requestTime) {
        if (fromDate == null && toDate == null) {
            return null;
        }
        Instant end = toDate == null ? requestTime : toDate;
        if (end == null || (fromDate != null && !fromDate.isBefore(end))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        return end;
    }

    /** Kiểm định dạng và giới hạn danh sách mã đầu vào; không kiểm tra tồn tại hoặc quy tắc nghiệp vụ. */
    public static boolean invalidCodes(Collection<String> codes, int maxSize) {
        return codes != null && (codes.size() > maxSize
                || codes.stream().anyMatch(code -> code == null || code.isBlank()));
    }

    /** Tập null/rỗng không lọc; ID được khai báo phải dương và nằm trong giới hạn đầu vào. */
    public static boolean invalidIds(Collection<Long> ids, int maxSize) {
        return ids != null && (ids.size() > maxSize || ids.stream().anyMatch(id -> id == null || id <= 0));
    }

    /** Có bộ lọc mã nhưng không resolve được ID thì phải trả rỗng, không bỏ bộ lọc. */
    public static boolean emptyResolved(Collection<String> codes, Collection<Long> ids) {
        return ObjectUtils.isNotEmpty(codes) && ObjectUtils.isEmpty(ids);
    }

    public static void requireActiveInventoryItems(Set<Long> ids, Map<Long, ItemDTO> items) {
        for (Long id : ids) {
            ItemDTO item = items.get(id);
            if (item == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_not_found_or_inactive, id);
            }
            ApplicationConstants.ValidationCode error = inventoryItemError(item);
            if (error != null) {
                throw new BusinessException(error, item.getCode());
            }
        }
    }

    /** Kiem tra tren Item da nap; khong query/cache hay quet lai danh sach giao dich. */
    public static ApplicationConstants.ValidationCode inventoryItemError(ItemDTO item) {
        if (item == null) return null;
        if (Objects.equals(item.getStatus(), ApplicationConstants.ENTITY_INACTIVE)) {
            return ApplicationConstants.ValidationCode.item_validate_inactive;
        }
        return Boolean.FALSE.equals(item.getStock()) || ApplicationConstants.ItemType.isNonInventory(item.getItemType())
                ? ApplicationConstants.ValidationCode.item_validate_non_inventory_type : null;
    }

    /** Lay message da quoc ngu tu ma validation dung chung. */
    public static String resolveMessage(
            ApplicationConstants.ValidationCode code,
            Object... args
    ) {
        return MessageContext.getMessage(code.getMsg(), args);
    }

    public static void validateStatus(Integer status) {
        Set<Integer> allowed = Set.of(
                ApplicationConstants.STATUS_NEW,
                ApplicationConstants.STATUS_RE_OPEN
        );

        if (!allowed.contains(status)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }
    }

    public static void validateStatusCancel(Integer status) {
        Set<Integer> allowed = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED
        );

        if (!allowed.contains(status)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_support_state);
        }
    }

    public static boolean isCancelDocument(String transaction, String refType) {
        Set<String> allowed = Set.of(
                TransactionType.GR.getValue(),
                TransactionType.GI.getValue()
        );

        return allowed.contains(transaction)
                && ObjectUtils.isNotEmpty(refType)
                && RefType.DOCUMENT_CANCEL.getValue().equalsIgnoreCase(refType);
    }

    public static void validateAndUpdateQuantity(
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            Long id,
            String refCode,
            double quantity,
            double oldQuantity,
            double checkQuantity, // So luong quy doi de check
            Map<String, Double> quantityUsedByMap,
            Map<String, Double> updateQuantityByMap,
            ApplicationConstants.ValidationCode validationCode
    ) {
        // Tong so luong da dung o cac chung tu khac
        double totalUsedInOthers = quantityUsedByMap.getOrDefault(refCode, 0.0);

        // So luong moi = (Thay doi hien tai) + (Da dung o chuc tu khac)
        double newQuantity = totalUsedInOthers - oldQuantity + quantity;

        // Kiem tra co vuot so luong cho phep khong
        if (checkQuantity - newQuantity < 0) {
            handleInfoMessages(showError, infoMessages, id, "quantity", validationCode);
        } else {
            updateQuantityByMap.put(refCode, newQuantity);
        }
    }

    public static <K, V> void checkExists(Map<K, V> map, K key, BusinessState error) {
        if (ObjectUtils.isNotEmpty(key) && !map.containsKey(key)) {
            throw new BusinessException(error);
        }
    }

    public static void handleInfoMessages(
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            Long id,
            String field,
            ApplicationConstants.ValidationCode validationCode,
            Object... args
    ) {
        if (!showError) {
            throw new BusinessException(validationCode.getCode(),
                    MessageContext.getMessage(validationCode.getMsg(), args));
        }
        handleInfoMessageText(
                showError, infoMessages, id, field,
                MessageContext.getMessage(validationCode.getMsg(), args)
        );
    }

    /**
     * Xu ly message da duoc resolve san cho hai luong validate:
     * ghi loi theo row khi showError=true, hoac throw khi showError=false.
     */
    public static void handleInfoMessageText(
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            Long id,
            String field,
            String message
    ) {
        if (!showError) {
            throw new BusinessException(message);
        }

        InfoMessageDTO infoMessageDTO = InfoMessageDTO.builder()
                .field(field)
                .message(message)
                .build();

        // computeIfAbsent de thread-safe khi tao list
        infoMessages.computeIfAbsent(id, k -> Collections.synchronizedList(new ArrayList<>()))
                .add(infoMessageDTO);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> handleError(Map<String, Object> existingResult,
                                                  ApplicationConstants.ValidationCode code,
                                                  boolean isThrow,
                                                  Object... args) {
        if (isThrow) {
            throw new BusinessException(code.getCode(), MessageContext.getMessage(code.getMsg(), args));
        }

        // Nếu chưa có result thì tạo mới
        if (ObjectUtils.isNotEmpty(existingResult)) {
            Map<String, Object> result = new HashMap<>();
            result.put("status", "error");
            result.put("messages", new ArrayList<>(List.of(
                    MessageContext.getMessage(code.getMsg(), args)
            )));
            return result;
        }

        // Neu da co messages thì append thêm
        List<String> messages = (List<String>) existingResult.get("messages");
        if (messages == null) {
            messages = new ArrayList<>();
            existingResult.put("messages", messages);
        }
        messages.add(MessageContext.getMessage(code.getMsg(), args));

        existingResult.put("status", "error");
        return existingResult;
    }

    @SuppressWarnings("unchecked")
    public static void addMessage(Map<String, Object> result, String message) {
        result.putIfAbsent("status", "error");

        List<String> messages = (List<String>) result.computeIfAbsent(
                "messages",
                k -> new ArrayList<String>()
        );
        messages.add(message);
    }

    @SuppressWarnings("unchecked")
    public static void handleError(
            Map<Long, Object> errors,
            Long id,
            String field,
            ApplicationConstants.ValidationCode validationCode,
            boolean showError
    ) {
        if (showError) {
            String message = MessageContext.getMessage(validationCode.getMsg());

            Map<String, String> detail = (Map<String, String>) errors.computeIfAbsent(
                    id,
                    k -> new HashMap<>()
            );

            detail.compute(field, (k, v) -> v == null ? message : v + "; " + message);
        } else {
            throw new BusinessException(validationCode);
        }
    }

    public static void handleErrorByKey(
            Map<String, List<String>> errors,
            String key,
            ApplicationConstants.ValidationCode validationCode,
            boolean isThrow,
            Object... args
    ) {
        if (isThrow) {
            throw new BusinessException(validationCode);
        } else {
            String message = MessageContext.getMessage(validationCode.getMsg(), args);

            errors.computeIfAbsent(key, k -> new ArrayList<>()).add(message);
        }
    }

    public static void throwIfHasErrors(Map<String, List<String>> errors) {
        if (errors != null && !errors.isEmpty()) {
            throw new BusinessException("Validation error: " + errors);
        }
    }

    public static void resolveWarehouseOrLocation(
            RequestContext context,
            InvTransactionDTO record,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            Long checkId,
            String fieldName, // "location" hoặc "toLocation"
            String overrideSiteCode
    ) {
        String inputLocationCode = record.getLocationCode();
        String inputWarehouseCode = record.getWarehouseCode();
        WarehouseLocationDTO locationDTO = resolveByCodeThenId(
                inputLocationCode, record.getLocationId(),
                refResponse.getWarehouseLocationDTOMap(),
                refResponse.getWarehouseLocationDTOByIdMap());

        boolean hasWarehouseInput = record.getWarehouseId() != null
                || ObjectUtils.isNotEmpty(inputWarehouseCode);
        WarehouseDTO requestedWarehouseDTO = resolveByCodeThenId(
                inputWarehouseCode, record.getWarehouseId(),
                refResponse.getWarehouseDTOMap(), refResponse.getWarehouseDTOByIdMap());
        if (hasWarehouseInput && requestedWarehouseDTO == null) {
            handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found_detail,
                    referenceValue(inputWarehouseCode, record.getWarehouseId()));
            return;
        }

        WarehouseDTO locationWarehouseDTO = null;
        if (locationDTO != null) {
            locationWarehouseDTO = resolveByCodeThenId(
                    locationDTO.getWarehouseCode(), locationDTO.getWarehouseId(),
                    refResponse.getWarehouseDTOMap(), refResponse.getWarehouseDTOByIdMap());
        }
        if (requestedWarehouseDTO != null && locationWarehouseDTO != null) {
            boolean sameWarehouse =
                    (requestedWarehouseDTO.getId() != null
                            && Objects.equals(requestedWarehouseDTO.getId(), locationWarehouseDTO.getId()))
                    || (ObjectUtils.isNotEmpty(requestedWarehouseDTO.getCode())
                            && Objects.equals(requestedWarehouseDTO.getCode(), locationWarehouseDTO.getCode()));
            if (!sameWarehouse) {
                handleInfoMessages(showError, infoMessages, checkId, fieldName,
                        ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
                return;
            }
        }

        WarehouseDTO warehouseDTO = requestedWarehouseDTO != null
                ? requestedWarehouseDTO : locationWarehouseDTO;
        if (warehouseDTO == null && ObjectUtils.isNotEmpty(inputLocationCode)) {
            warehouseDTO = refResponse.getWarehouseDTOMap().get(inputLocationCode);
        }
        if (warehouseDTO == null && locationDTO == null && record.getLocationId() != null) {
            warehouseDTO = refResponse.getWarehouseDTOByIdMap().get(record.getLocationId());
        }
        if (warehouseDTO == null) {
            handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                    ObjectUtils.isEmpty(inputWarehouseCode) && record.getWarehouseId() == null
                            && ObjectUtils.isEmpty(inputLocationCode)
                            ? ApplicationConstants.ValidationCode.warehouse_code_required
                            : ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            return;
        }

        String requestedSiteCode = overrideSiteCode != null
                ? overrideSiteCode : record.getSiteCode();
        boolean hasSiteInput = record.getSiteId() != null
                || ObjectUtils.isNotEmpty(requestedSiteCode);
        SiteDTO requestedSiteDTO = resolveByCodeThenId(
                requestedSiteCode, record.getSiteId(),
                refResponse.getSiteDTOMap(), refResponse.getSiteDTOByIdMap());
        if (hasSiteInput && requestedSiteDTO == null) {
            handleInfoMessages(showError, infoMessages, checkId, "site",
                    ApplicationConstants.ValidationCode.inv_header_validate_not_found_site_detail,
                    referenceValue(requestedSiteCode, record.getSiteId()));
            return;
        }

        SiteDTO warehouseSiteDTO = resolveByCodeThenId(
                warehouseDTO.getSiteCode(), warehouseDTO.getSiteId(),
                refResponse.getSiteDTOMap(), refResponse.getSiteDTOByIdMap());
        if (requestedSiteDTO != null && warehouseSiteDTO != null) {
            boolean sameSite =
                    (requestedSiteDTO.getId() != null
                            && Objects.equals(requestedSiteDTO.getId(), warehouseSiteDTO.getId()))
                    || (ObjectUtils.isNotEmpty(requestedSiteDTO.getCode())
                            && Objects.equals(requestedSiteDTO.getCode(), warehouseSiteDTO.getCode()));
            if (!sameSite) {
                handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                        ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
                return;
            }
        }

        SiteDTO siteDTO = requestedSiteDTO != null ? requestedSiteDTO : warehouseSiteDTO;
        if (siteDTO == null) {
            handleInfoMessages(showError, infoMessages, checkId, "site",
                    ObjectUtils.isEmpty(requestedSiteCode) && record.getSiteId() == null
                            ? ApplicationConstants.ValidationCode.inv_header_validate_required_site_code
                            : ApplicationConstants.ValidationCode.inv_header_validate_not_found_site);
            return;
        }

        boolean warehouseMatchesSite =
                (warehouseDTO.getSiteId() != null && siteDTO.getId() != null
                        && Objects.equals(warehouseDTO.getSiteId(), siteDTO.getId()))
                || (ObjectUtils.isNotEmpty(warehouseDTO.getSiteCode())
                        && Objects.equals(warehouseDTO.getSiteCode(), siteDTO.getCode()));
        if (!warehouseMatchesSite) {
            handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_equals_site_id);
            return;
        }

        record.setSiteId(siteDTO.getId());
        record.setSiteCode(siteDTO.getCode());
        record.setWarehouseId(warehouseDTO.getId());
        record.setWarehouseCode(warehouseDTO.getCode());

        boolean siteUsesLocation = Boolean.TRUE.equals(siteDTO.getIsLocation());
        if (!siteUsesLocation) {
            if (locationDTO != null
                    && locationDTO.getLevel() != null
                    && locationDTO.getLevel() > 0) {
                handleInfoMessages(showError, infoMessages, checkId, fieldName,
                        ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
                return;
            }
            record.setLocationId(null);
            record.setLocationCode(warehouseDTO.getCode());
            record.setLocationType(Optional.ofNullable(warehouseDTO.getType())
                    .orElse(ApplicationConstants.WarehouseType.WAREHOUSE.getValue()));
            return;
        }

        if (locationDTO == null
                || Objects.equals(locationDTO.getCode(), warehouseDTO.getCode())
                || locationDTO.getLevel() == null
                || locationDTO.getLevel() <= 0) {
            handleInfoMessages(showError, infoMessages, checkId, fieldName,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required);
            return;
        }

        boolean locationMatchesWarehouse =
                (locationDTO.getWarehouseId() != null && warehouseDTO.getId() != null
                        && Objects.equals(locationDTO.getWarehouseId(), warehouseDTO.getId()))
                || Objects.equals(locationDTO.getWarehouseCode(), warehouseDTO.getCode());
        boolean locationMatchesSite =
                locationDTO.getSiteId() != null && siteDTO.getId() != null
                        ? Objects.equals(locationDTO.getSiteId(), siteDTO.getId())
                        : ObjectUtils.isNotEmpty(locationDTO.getSiteCode())
                        && Objects.equals(locationDTO.getSiteCode(), siteDTO.getCode());
        if (!locationMatchesWarehouse) {
            handleInfoMessages(showError, infoMessages, checkId, fieldName,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
            return;
        }
        if (!locationMatchesSite) {
            handleInfoMessages(showError, infoMessages, checkId, fieldName,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_equals_site_id);
            return;
        }

        if (!Boolean.TRUE.equals(locationDTO.getIsLeaf())) {
            handleInfoMessages(showError, infoMessages, checkId, fieldName,
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
            return;
        }

        String maxLocationType = warehouseDTO.getMaxLocationType();
        if (ObjectUtils.isNotEmpty(maxLocationType)
                && !ApplicationConstants.WarehouseType.fromValue(maxLocationType)
                    .allowType(ApplicationConstants.WarehouseType.fromValue(locationDTO.getType()))) {
            handleInfoMessages(
                    showError, infoMessages, checkId, fieldName,
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_site_used,
                    maxLocationType
            );
            return;
        }

        record.setLocationId(locationDTO.getId());
        record.setLocationCode(locationDTO.getCode());
        record.setLocationType(locationDTO.getType());
    }

    /**
     * Bộ nhớ kiểm trùng riêng cho một phiếu/request, dùng ngay trong vòng validate đang có.
     * Khóa chỉ gồm hàng/nhà máy/kho/vị trí; đơn vị, số lượng, lô và tham chiếu không tách dòng.
     * Chỉ tra snapshot RAM, không gọi repository/API/save. Cấp kho NULL/0 tách khỏi cấp vị trí.
     */
    public static final class ItemStorageDuplicates {

        private final Set<ItemStorageKey> seen = new HashSet<>();

        public static boolean isDiscountItem(BaseTransactionDTO row) {
            return row instanceof InvTransactionDTO inv && Boolean.TRUE.equals(inv.getIsDiscountItem());
        }

        public static boolean hasReference(Long refId, String refCode, String refHeaderCode) {
            return (refId != null && refId > 0)
                    || StringUtils.isNotBlank(refCode)
                    || StringUtils.isNotBlank(refHeaderCode);
        }

        public boolean add(BaseTransactionDTO row, RefTransactionResponse references) {
            if (row == null || isDiscountItem(row)
                    || hasReference(row.getRefId(), row.getRefCode(), row.getRefHeaderCode())) {
                return true;
            }
            StorageReference storage = resolveStorage(row.getWarehouseCode(), row.getWarehouseId(),
                    row.getLocationCode(), row.getLocationId(), references);
            ItemDTO item = resolveByCodeThenId(row.getItemCode(), row.getItemId(),
                    references.getItemDTOMap(), references.getItemDTOByIdMap());
            WarehouseDTO warehouse = resolveByCodeThenId(storage.warehouseCode, storage.warehouseId,
                    references.getWarehouseDTOMap(), references.getWarehouseDTOByIdMap());
            SiteDTO site = resolveByCodeThenId(row.getSiteCode(), row.getSiteId(),
                    references.getSiteDTOMap(), references.getSiteDTOByIdMap());
            Long siteId = warehouse != null && warehouse.getSiteId() != null
                    ? warehouse.getSiteId() : site != null ? site.getId() : row.getSiteId();
            return register(new ItemStorageKey(item != null ? item.getId() : row.getItemId(),
                    siteId, storage.warehouseId, storage.locationId));
        }

        public boolean add(BaseTransactionDTO row) {
            if (row == null || isDiscountItem(row)
                    || hasReference(row.getRefId(), row.getRefCode(), row.getRefHeaderCode())) {
                return true;
            }
            return register(key(row.getItemId(), row.getSiteId(), row.getWarehouseId(), row.getLocationId()));
        }

        /** Nạp dòng cũ không bị sửa/xóa bằng một cursor trước vòng xử lý payload. */
        public void seed(Long itemId, Long siteId, Long warehouseId, Long locationId) {
            register(key(itemId, siteId, warehouseId, locationId));
        }

        private ItemStorageKey key(Long itemId, Long siteId, Long warehouseId, Long locationId) {
            return new ItemStorageKey(itemId, siteId, warehouseId,
                    locationId == null || locationId == 0 ? null : locationId);
        }

        private boolean register(ItemStorageKey key) {
            // Dữ liệu thiếu khóa để validator tham chiếu hiện hữu báo đúng lỗi bắt buộc trước.
            if (key.itemId == null || key.siteId == null || key.warehouseId == null) {
                return true;
            }
            ItemStorageKey normalized = key(key.itemId, key.siteId, key.warehouseId, key.locationId);
            return seen.add(normalized);
        }

        public static Object[] messageArgs(String headerCode, BaseTransactionDTO row) {
            return new Object[]{label(headerCode), label(row.getItemCode()), label(row.getSiteCode()),
                    label(row.getWarehouseCode()), label(row.getLocationCode())};
        }

        /** Dòng chỉ gửi ID vẫn hiển thị mã thân thiện từ snapshot đã nạp; không query thêm để tạo thông báo. */
        public static Object[] messageArgs(
                String headerCode, BaseTransactionDTO row, RefTransactionResponse references
        ) {
            StorageReference storage = resolveStorage(row.getWarehouseCode(), row.getWarehouseId(),
                    row.getLocationCode(), row.getLocationId(), references);
            ItemDTO item = resolveByCodeThenId(row.getItemCode(), row.getItemId(),
                    references.getItemDTOMap(), references.getItemDTOByIdMap());
            WarehouseDTO warehouse = resolveByCodeThenId(storage.warehouseCode, storage.warehouseId,
                    references.getWarehouseDTOMap(), references.getWarehouseDTOByIdMap());
            SiteDTO site = warehouse == null ? resolveByCodeThenId(row.getSiteCode(), row.getSiteId(),
                    references.getSiteDTOMap(), references.getSiteDTOByIdMap())
                    : resolveByCodeThenId(warehouse.getSiteCode(), warehouse.getSiteId(),
                            references.getSiteDTOMap(), references.getSiteDTOByIdMap());
            return new Object[]{label(headerCode), label(item == null ? row.getItemCode() : item.getCode()),
                    label(site == null ? row.getSiteCode() : site.getCode()), label(storage.warehouseCode),
                    storage.locationId == null || storage.locationId == 0 ? "-" : label(storage.locationCode)};
        }

        private static String label(String code) {
            return code == null || code.isBlank() ? "-" : code;
        }

        private record ItemStorageKey(Long itemId, Long siteId, Long warehouseId, Long locationId) {
        }
    }

    public static void normalizeStorageForPersistence(RefTransactionResponse references) {
        if (references == null) return;

        references.getInvTransactionDTOMap().values()
                .forEach(dto -> normalizeStorageForPersistence(dto, references));
        references.getLotTransactionDTOMap().values()
                .forEach(dto -> normalizeStorageForPersistence(dto, references));
    }

    private static void normalizeStorageForPersistence(
            BaseTransactionDTO dto, RefTransactionResponse references
    ) {
        StorageReference storage = resolveStorage(
                dto.getWarehouseCode(), dto.getWarehouseId(),
                dto.getLocationCode(), dto.getLocationId(), references);
        if (storage.warehouseId == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
        }
        dto.setWarehouseId(storage.warehouseId);
        dto.setWarehouseCode(storage.warehouseCode);
        dto.setLocationId(storage.locationId);
        if (storage.locationCode != null) dto.setLocationCode(storage.locationCode);
    }

    private static StorageReference resolveStorage(
            String warehouseCode, Long warehouseId,
            String locationCode, Long locationId,
            RefTransactionResponse references
    ) {
        WarehouseLocationDTO location = resolveByCodeThenId(
                locationCode, locationId,
                references.getWarehouseLocationDTOMap(),
                references.getWarehouseLocationDTOByIdMap());
        WarehouseDTO warehouse = resolveByCodeThenId(
                warehouseCode, warehouseId,
                references.getWarehouseDTOMap(), references.getWarehouseDTOByIdMap());

        if (warehouse == null && location != null) {
            warehouse = resolveByCodeThenId(
                    location.getWarehouseCode(), location.getWarehouseId(),
                    references.getWarehouseDTOMap(), references.getWarehouseDTOByIdMap());
        }
        if (warehouse == null && ObjectUtils.isNotEmpty(locationCode)) {
            warehouse = references.getWarehouseDTOMap().get(locationCode);
        }
        if (warehouse == null && locationId != null) {
            warehouse = references.getWarehouseDTOByIdMap().get(locationId);
        }

        Long resolvedWarehouseId = warehouse != null ? warehouse.getId() : warehouseId;
        String resolvedWarehouseCode = warehouse != null ? warehouse.getCode() : warehouseCode;
        if (resolvedWarehouseId == null && location != null) {
            resolvedWarehouseId = location.getWarehouseId();
        }
        if (ObjectUtils.isEmpty(resolvedWarehouseCode) && location != null) {
            resolvedWarehouseCode = location.getWarehouseCode();
        }

        boolean realLocation = location != null
                && location.getId() != null
                && location.getLevel() != null
                && location.getLevel() > 0
                && !Objects.equals(location.getId(), resolvedWarehouseId)
                && ((resolvedWarehouseId != null
                        && Objects.equals(location.getWarehouseId(), resolvedWarehouseId))
                    || (ObjectUtils.isNotEmpty(resolvedWarehouseCode)
                        && Objects.equals(location.getWarehouseCode(), resolvedWarehouseCode)));

        Long resolvedLocationId = location == null
                ? (Objects.equals(locationId, resolvedWarehouseId) ? null : locationId)
                : (realLocation ? location.getId() : null);

        return new StorageReference(
                resolvedWarehouseId,
                resolvedWarehouseCode,
                resolvedLocationId,
                realLocation ? location.getCode() : locationCode);
    }

    public static <T> T resolveByCodeThenId(
            String code, Long id, Map<String, T> byCode, Map<Long, T> byId
    ) {
        T result = byCode != null && ObjectUtils.isNotEmpty(code) ? byCode.get(code) : null;
        return result != null || byId == null || id == null ? result : byId.get(id);
    }

    public static String referenceValue(String code, Long id) {
        return ObjectUtils.isNotEmpty(code) ? code : String.valueOf(id);
    }

    private static final class StorageReference {
        private final Long warehouseId;
        private final String warehouseCode;
        private final Long locationId;
        private final String locationCode;

        private StorageReference(
                Long warehouseId, String warehouseCode,
                Long locationId, String locationCode
        ) {
            this.warehouseId = warehouseId;
            this.warehouseCode = warehouseCode;
            this.locationId = locationId;
            this.locationCode = locationCode;
        }
    }

}
