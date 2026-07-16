package com.xdp.inv.utils;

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

import java.util.*;

public class ValidateUtils {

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
        if (showError) {
            InfoMessageDTO infoMessageDTO = InfoMessageDTO.builder()
                    .field(field)
                    .message(MessageContext.getMessage(validationCode.getMsg(), args))
                    .build();

            // computeIfAbsent de thread-safe khi tao list
            infoMessages.computeIfAbsent(id, k -> Collections.synchronizedList(new ArrayList<>()))
                    .add(infoMessageDTO);

        } else {
            throw new BusinessException(MessageContext.getMessage(validationCode.getMsg(), args));
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> handleError(Map<String, Object> existingResult,
                                                  ApplicationConstants.ValidationCode code,
                                                  boolean isThrow) {
        if (isThrow) {
            throw new BusinessException(code);
        }

        // Nếu chưa có result thì tạo mới
        if (ObjectUtils.isNotEmpty(existingResult)) {
            Map<String, Object> result = new HashMap<>();
            result.put("status", "error");
            result.put("messages", new ArrayList<>(List.of(
                    MessageContext.getMessage(code.getMsg())
            )));
            return result;
        }

        // Neu da co messages thì append thêm
        List<String> messages = (List<String>) existingResult.get("messages");
        if (messages == null) {
            messages = new ArrayList<>();
            existingResult.put("messages", messages);
        }
        messages.add(MessageContext.getMessage(code.getMsg()));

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
        String siteCode = overrideSiteCode != null ? overrideSiteCode : record.getSiteCode();
        if (ObjectUtils.isEmpty(siteCode)) {
            String tempWhCode = null;
            String inputLocationCode = record.getLocationCode();
            String inputWarehouseCode = record.getWarehouseCode();

            if (ObjectUtils.isNotEmpty(inputWarehouseCode)) {
                tempWhCode = inputWarehouseCode;
            } else if (ObjectUtils.isNotEmpty(inputLocationCode)) {
                WarehouseLocationDTO loc = refResponse.getWarehouseLocationDTOMap().get(inputLocationCode);
                if (loc != null) {
                    tempWhCode = loc.getWarehouseCode();
                } else {
                    tempWhCode = inputLocationCode;
                }
            }

            if (tempWhCode != null) {
                WarehouseDTO wh = refResponse.getWarehouseDTOMap().get(tempWhCode);
                if (wh != null) {
                    siteCode = wh.getSiteCode();
                }
            }
        }

        if (ObjectUtils.isNotEmpty(siteCode)) {
            record.setSiteCode(siteCode);
        }

        SiteDTO siteDTO = null;
        if (ObjectUtils.isNotEmpty(siteCode)) {
            siteDTO = refResponse.getSiteDTOMap().get(siteCode);
        }

        String configType = ApplicationConstants.SITE_CONFIG_LOCATION;
        if (siteDTO != null) {
            configType = siteDTO.getWarehouseOrLocation();
        }

        String inputLocationCode = record.getLocationCode();
        String inputWarehouseCode = record.getWarehouseCode();

        String resolvedWarehouseCode;
        String resolvedLocationCode;
        String locationType;
        WarehouseLocationDTO locationDTO;

        if (ApplicationConstants.SITE_CONFIG_WAREHOUSE.equalsIgnoreCase(configType)) {
            String codeToCheck = ObjectUtils.isNotEmpty(inputWarehouseCode) ? inputWarehouseCode : inputLocationCode;

            if (ObjectUtils.isEmpty(codeToCheck)) {
                handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                        ApplicationConstants.ValidationCode.warehouse_code_required);
                return;
            }

            WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().get(codeToCheck);
            if (ObjectUtils.isNotEmpty(warehouseDTO) && ObjectUtils.isNotEmpty(warehouseDTO.getCode())) {
                resolvedWarehouseCode = warehouseDTO.getCode();
                resolvedLocationCode = warehouseDTO.getCode();
                locationType = Optional.ofNullable(warehouseDTO.getType())
                        .orElse(ApplicationConstants.WarehouseType.WAREHOUSE.getValue());
            } else {
                handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                        ApplicationConstants.ValidationCode.warehouse_validate_not_found);
                return;
            }
        } else {
//            if (ObjectUtils.isEmpty(inputLocationCode)) {
//                handleInfoMessages(showError, infoMessages, checkId, fieldName,
//                        ApplicationConstants.ValidationCode.warehouse_location_validate_required);
//                return;
//            }

            locationDTO = refResponse.getWarehouseLocationDTOMap().get(inputLocationCode);
            if (ObjectUtils.isNotEmpty(locationDTO)) {
                resolvedWarehouseCode = locationDTO.getWarehouseCode();

//                if (locationDTO.getLevel() != null && locationDTO.getLevel() == 0) {
//                    handleInfoMessages(showError, infoMessages, checkId, fieldName,
//                            ApplicationConstants.ValidationCode.warehouse_location_validate_required);
//                    return;
//                }

                if (locationDTO.getLevel() != null && locationDTO.getLevel() > 0) {
                    if (Boolean.FALSE.equals(locationDTO.getIsLeaf())) {
                        handleInfoMessages(showError, infoMessages, checkId, fieldName,
                                ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                    }
                }
                resolvedLocationCode = locationDTO.getCode();
                locationType = locationDTO.getType();
            } else {
                WarehouseDTO warehouseDTO = refResponse.getWarehouseDTOMap().get(inputLocationCode);
                if (ObjectUtils.isNotEmpty(warehouseDTO)) {
                    handleInfoMessages(showError, infoMessages, checkId, fieldName,
                            ApplicationConstants.ValidationCode.warehouse_location_validate_required);
                } else {
                    handleInfoMessages(showError, infoMessages, checkId, fieldName,
                            ApplicationConstants.ValidationCode.warehouse_validate_not_found);
                }
                return;
            }
        }

        record.setWarehouseCode(resolvedWarehouseCode);
        record.setLocationCode(resolvedLocationCode);
        if (ObjectUtils.isNotEmpty(locationType)) {
            record.setLocationType(locationType);
        }

        WarehouseDTO whDTO = refResponse.getWarehouseDTOMap().get(resolvedWarehouseCode);
        if (whDTO == null || ObjectUtils.isEmpty(whDTO.getCode())) {
            handleInfoMessages(showError, infoMessages, checkId, "warehouse",
                    ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            return;
        }

        String configWarehouse = whDTO.getMaxLocationType();
        if (ObjectUtils.isNotEmpty(configWarehouse)) {
            String targetType = locationType;
            boolean isSameLocation = Objects.equals(resolvedLocationCode, resolvedWarehouseCode);
            String errField = isSameLocation ? "warehouse" : fieldName;

            if (!configWarehouse.equalsIgnoreCase(targetType)) {
                handleInfoMessages(
                        showError, infoMessages, checkId, errField,
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_site_used,
                        configWarehouse
                );
            }
        }
    }

}
