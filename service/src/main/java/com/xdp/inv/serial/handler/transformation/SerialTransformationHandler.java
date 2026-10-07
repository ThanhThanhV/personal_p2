package com.xdp.inv.serial.handler.transformation;

import com.xdp.inv.dto.request.SerialMergeRequest;
import com.xdp.inv.dto.request.SerialReplacementRequest;
import com.xdp.inv.dto.request.SerialSplitRequest;
import com.xdp.inv.dto.response.SerialTransformationResponse;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.LatestActiveSerialTransaction;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialRelationType;
import com.xdp.inv.serial.domain.SerialTransformationType;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Xu ly cac bien doi vat ly cua serial ma khong tao them bang nghiep vu.
 *
 * <p>REPLACE bao toan so luong: mot serial cu duoc doi thanh mot serial moi tai
 * dung vi tri ton. SPLIT/MERGE chi ghi quan he sau khi cac phieu GI/ADJ-OUT va
 * GR/ADJ-IN da posting so luong, lot va gia. Cach nay ngan module serial tu y
 * tang/giam ton kho ma khong co chung tu.</p>
 */
@Component
@RequiredArgsConstructor
public class SerialTransformationHandler {

    private static final int MAX_REASON_LENGTH = 1_000;

    private final SerialRepo serialRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialTransactionRepo serialTransactionRepository;
    private final SerialInventoryCustomRepo customRepository;
    private final SerialCodeGenerationSupport codeGenerationSupport;

    /** Doi serial/thiet bi 1-1 va giu nguyen item, lot, site, kho, vi tri. */
    public SerialTransformationResponse replace(
            RequestContext context,
            SerialReplacementRequest request
    ) {
        if (request == null) {
            throw new BusinessException(ValidationCode.serial_validate_transformation_request_required);
        }
        String sourceCode = normalizeRequiredCode(request.getSourceSerialCode());
        String supplierCode = normalizeOptionalCode(request.getReplacementSupplierSerialCode());
        String referenceCode = normalizeRequiredCode(request.getReferenceCode());
        String reason = normalizeReason(request.getReason());
        requireTransformationReferenceAvailable(
                context, SerialTransformationType.REPLACE, referenceCode);
        if (supplierCode != null && supplierCode.equals(sourceCode)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_code_duplicate, supplierCode);
        }

        Serial source = resolve(context, Set.of(sourceCode)).get(sourceCode);
        customRepository.lockSerialIds(context, Set.of(source.getId()));
        SerialInventory sourceInventory = requireAvailableInventory(context, source);
        requireNoReservations(context, Set.of(source.getId()));

        if (supplierCode != null && !serialRepository
                .findByCompanyIdAndNormalizedAnySerialCodeIn(
                        context.getCompanyId(), Set.of(supplierCode)).isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_namespace_ambiguous, supplierCode);
        }
        String internalCode = codeGenerationSupport.generate(context, 1).getFirst();
        Serial replacement = Serial.replacement(
                context, source, internalCode, supplierCode);
        SerialInventory targetInventory = SerialInventory.replacement(
                context, sourceInventory, replacement);
        Long transformationId = SnowflakeId.getInstance().nextId();
        List<SerialTransaction> histories = edge(
                source, replacement, sourceInventory, targetInventory,
                transformationId, SerialTransformationType.REPLACE,
                referenceCode, reason);

        try {
            customRepository.insertSerials(context, List.of(replacement));
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(
                    ValidationCode.serial_validate_namespace_ambiguous,
                    supplierCode != null ? supplierCode : internalCode);
        }
        int changed = serialRepository.updateStateBySnapshot(
                context.getCompanyId(), source.getId(), SerialState.ACTIVE.getValue(),
                SerialState.REPLACED.getValue(), Objects.requireNonNullElse(source.getVersion(), 0L));
        int removed = customRepository.deleteAvailableAtPositions(
                context, List.of(sourceInventory));
        if (changed != 1 || removed != 1) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_concurrent_changed,
                    sourceCode);
        }
        customRepository.insertInventories(context, List.of(targetInventory));
        customRepository.insertSerialTransactions(context, histories);
        return response(transformationId, SerialTransformationType.REPLACE,
                referenceCode, List.of(source), List.of(replacement));
    }

    /** Ghi quan he 1-N sau khi chung tu kho da giam nguon va tang cac dich. */
    public SerialTransformationResponse split(
            RequestContext context,
            SerialSplitRequest request
    ) {
        if (request == null || request.getTargetSerialCodes() == null
                || request.getTargetSerialCodes().size() < 2) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_cardinality_invalid,
                    SerialTransformationType.SPLIT);
        }
        return relate(context, SerialTransformationType.SPLIT,
                List.of(request.getSourceSerialCode()), request.getTargetSerialCodes(),
                request.getReferenceCode(), request.getReason());
    }

    /** Ghi quan he N-1 sau khi chung tu kho da giam cac nguon va tang dich. */
    public SerialTransformationResponse merge(
            RequestContext context,
            SerialMergeRequest request
    ) {
        if (request == null || request.getSourceSerialCodes() == null
                || request.getSourceSerialCodes().size() < 2) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_cardinality_invalid,
                    SerialTransformationType.MERGE);
        }
        return relate(context, SerialTransformationType.MERGE,
                request.getSourceSerialCodes(), List.of(request.getTargetSerialCode()),
                request.getReferenceCode(), request.getReason());
    }

    private SerialTransformationResponse relate(
            RequestContext context,
            SerialTransformationType type,
            List<String> rawSourceCodes,
            List<String> rawTargetCodes,
            String rawReferenceCode,
            String rawReason
    ) {
        List<String> sourceCodes = normalizeDistinct(rawSourceCodes);
        List<String> targetCodes = normalizeDistinct(rawTargetCodes);
        String referenceCode = normalizeRequiredCode(rawReferenceCode);
        String reason = normalizeReason(rawReason);
        requireTransformationReferenceAvailable(context, type, referenceCode);
        Set<String> allCodes = new LinkedHashSet<>(sourceCodes);
        if (!allCodes.addAll(targetCodes)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_code_duplicate, "");
        }
        Map<String, Serial> byCode = resolve(context, allCodes);
        List<Serial> sources = sourceCodes.stream().map(byCode::get).toList();
        List<Serial> targets = targetCodes.stream().map(byCode::get).toList();
        Set<Long> sourceIds = sources.stream().map(Serial::getId).collect(Collectors.toSet());
        Set<Long> targetIds = targets.stream().map(Serial::getId).collect(Collectors.toSet());
        if (sourceIds.size() != sources.size() || targetIds.size() != targets.size()
                || sourceIds.stream().anyMatch(targetIds::contains)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_code_duplicate, "");
        }
        Set<Long> allIds = allCodes.stream().map(code -> byCode.get(code).getId())
                .collect(Collectors.toSet());
        customRepository.lockSerialIds(context, allIds);
        requireNoReservations(context, allIds);

        Map<Long, SerialInventory> inventoryBySerialId = serialInventoryRepository
                .findByCompanyIdAndSerialIdIn(context.getCompanyId(), allIds).stream()
                .collect(Collectors.toMap(SerialInventory::getSerialId, Function.identity()));
        requireConsumedSources(context, sources, inventoryBySerialId);
        for (Serial target : targets) {
            SerialInventory inventory = inventoryBySerialId.get(target.getId());
            if (!SerialState.ACTIVE.getValue().equals(target.getState())
                    || inventory == null
                    || !Objects.equals(inventory.getItemId(), target.getItemId())
                    || !SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                    || inventory.getQuantity() == null
                    || inventory.getQuantity().compareTo(BigDecimal.ONE) != 0) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transformation_target_not_available,
                        target.getSerialCode());
            }
        }

        Long transformationId = SnowflakeId.getInstance().nextId();
        List<SerialTransaction> histories = new ArrayList<>();
        for (Serial source : sources) {
            for (Serial target : targets) {
                histories.addAll(edge(source, target, null,
                        inventoryBySerialId.get(target.getId()), transformationId,
                        type, referenceCode, reason));
            }
        }
        try {
            customRepository.insertSerialTransactions(context, histories);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_concurrent_changed,
                    referenceCode);
        }
        return response(transformationId, type, referenceCode, sources, targets);
    }

    private void requireConsumedSources(
            RequestContext context,
            List<Serial> sources,
            Map<Long, SerialInventory> inventoryBySerialId
    ) {
        Set<Long> sourceIds = sources.stream().map(Serial::getId).collect(Collectors.toSet());
        Map<Long, LatestActiveSerialTransaction> latestBySerial = serialTransactionRepository
                .findLatestActiveBySerialIds(
                        context.getCompanyId(), sourceIds, SerialState.ACTIVE.getValue())
                .stream().collect(Collectors.toMap(
                        LatestActiveSerialTransaction::getSerialId, Function.identity()));
        for (Serial source : sources) {
            String latestTransaction = latestBySerial.containsKey(source.getId())
                    ? latestBySerial.get(source.getId()).getTransaction() : null;
            boolean consumed = TransactionType.GI.getValue().equals(latestTransaction)
                    || TransactionType.ADJ_OUT.getValue().equals(latestTransaction);
            if (!SerialState.ACTIVE.getValue().equals(source.getState())
                    || inventoryBySerialId.containsKey(source.getId()) || !consumed) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transformation_source_not_consumed,
                        source.getSerialCode());
            }
        }
    }

    private SerialInventory requireAvailableInventory(RequestContext context, Serial serial) {
        if (!SerialState.ACTIVE.getValue().equals(serial.getState())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_source_not_available,
                    serial.getSerialCode());
        }
        return serialInventoryRepository.findByCompanyIdAndSerialId(
                        context.getCompanyId(), serial.getId())
                .filter(inventory -> Objects.equals(inventory.getItemId(), serial.getItemId())
                        && SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                        && inventory.getQuantity() != null
                        && inventory.getQuantity().compareTo(BigDecimal.ONE) == 0)
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_transformation_source_not_available,
                        serial.getSerialCode()));
    }

    private void requireNoReservations(RequestContext context, Set<Long> serialIds) {
        List<SerialTransaction> reservations = serialTransactionRepository
                .findByCompanyIdAndSerialIdInAndState(
                        context.getCompanyId(), serialIds, SerialState.DRAFT.getValue());
        if (!reservations.isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_reservation_exists,
                    reservations.getFirst().getSerialId());
        }
    }

    private Map<String, Serial> resolve(RequestContext context, Set<String> codes) {
        List<Serial> serials = serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                context.getCompanyId(), codes);
        Map<String, Serial> result = new HashMap<>();
        for (Serial serial : serials) {
            putAlias(result, codes, serial.getSerialCode(), serial);
            putAlias(result, codes, serial.getSupplierSerialCode(), serial);
        }
        for (String code : codes) {
            if (!result.containsKey(code)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transformation_serial_not_found, code);
            }
        }
        return result;
    }

    private void putAlias(
            Map<String, Serial> result,
            Set<String> requestedCodes,
            String rawCode,
            Serial serial
    ) {
        String code = CodeValidator.normalizeCode(rawCode);
        if (code == null || !requestedCodes.contains(code)) {
            return;
        }
        Serial previous = result.putIfAbsent(code, serial);
        if (previous != null && !Objects.equals(previous.getId(), serial.getId())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_serial_ambiguous, code);
        }
    }

    private List<SerialTransaction> edge(
            Serial source,
            Serial target,
            SerialInventory sourcePosition,
            SerialInventory targetPosition,
            Long transformationId,
            SerialTransformationType type,
            String referenceCode,
            String reason
    ) {
        return List.of(
                SerialTransaction.transformation(source, target, sourcePosition,
                        transformationId, type, SerialRelationType.SOURCE,
                        referenceCode, reason),
                SerialTransaction.transformation(target, source, targetPosition,
                        transformationId, type, SerialRelationType.TARGET,
                        referenceCode, reason));
    }

    private SerialTransformationResponse response(
            Long transformationId,
            SerialTransformationType type,
            String referenceCode,
            List<Serial> sources,
            List<Serial> targets
    ) {
        return SerialTransformationResponse.builder()
                .transformationId(transformationId)
                .transformationType(type.name())
                .referenceCode(referenceCode)
                .sourceSerialCodes(sources.stream().map(Serial::getSerialCode).toList())
                .targetSerialCodes(targets.stream().map(Serial::getSerialCode).toList())
                .build();
    }

    private List<String> normalizeDistinct(List<String> rawCodes) {
        if (rawCodes == null || rawCodes.isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_code_required);
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String rawCode : rawCodes) {
            String code = normalizeRequiredCode(rawCode);
            if (!result.add(code)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transformation_code_duplicate, code);
            }
        }
        return List.copyOf(result);
    }

    private String normalizeRequiredCode(String rawCode) {
        String code = CodeValidator.normalizeCode(rawCode);
        if (code == null || code.isBlank()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_code_required);
        }
        if (!CodeValidator.isValidCode(code)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_code_invalid, rawCode);
        }
        return code;
    }

    private String normalizeOptionalCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return null;
        }
        return normalizeRequiredCode(rawCode);
    }

    private String normalizeReason(String rawReason) {
        if (rawReason == null || rawReason.isBlank()) {
            return null;
        }
        String reason = rawReason.trim();
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_reason_too_long,
                    MAX_REASON_LENGTH);
        }
        return reason;
    }

    /** Khoa reference va chan retry tao mot nhom transformation moi. */
    private void requireTransformationReferenceAvailable(
            RequestContext context,
            SerialTransformationType type,
            String referenceCode
    ) {
        if (customRepository.transformationReferenceExists(
                context, type.name(), referenceCode)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_concurrent_changed,
                    referenceCode);
        }
    }
}
