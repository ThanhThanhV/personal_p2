package com.xdp.inv.serial.handler.import_data;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialItemPolicy;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.support.SupplierSerialSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dau moi import ma serial nha cung cap.
 *
 * <p>Khong co headerId: tao master supplier truoc, chua co history va inventory.
 * Co headerId: tai su dung master da import hoac tao master con thieu, sau do
 * claim vao GR/ADJ-IN theo item, quantity va transactionCheckId neu caller cung cap.</p>
 */
@Component
@RequiredArgsConstructor
public class SerialImportHandler {

    private final SerialTransactionSupport transactionSupport;
    private final InvHeaderRepo headerRepository;
    private final ItemRepo itemRepository;
    private final SerialTransactionRepo serialTransactionRepository;
    private final SerialRepo serialRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final SerialReservationSupport reservationSupport;
    private final EntityManager entityManager;
    private final SupplierSerialSupport supplierSerialSupport;
    private final SerialCodeGenerationSupport codeGenerationSupport;

    /**
     * Import master supplier hoac gan mot snapshot day du vao GR/ADJ-IN.
     */
    public ImportResult importData(RequestContext context, ImportSerials request) {
        if (request == null || request.getSerials() == null || request.getSerials().isEmpty()) {
            throw new BusinessException(ValidationCode.request_required);
        }
        if (request.getHeaderId() == null) {
            return registerSupplierMasters(context, request.getSerials());
        }
        return assignSupplierSerials(context, request);
    }

    /** Import danh muc supplier truoc khi co GR; khong tao history hay inventory. */
    private ImportResult registerSupplierMasters(RequestContext context, List<SerialDTO> imports) {
        Set<String> itemCodes = new HashSet<>();
        Set<String> supplierSerialCodes = new HashSet<>();
        for (SerialDTO dto : imports) {
            if (dto == null) {
                throw new BusinessException(ValidationCode.invalid_request);
            }
            String itemCode = CodeValidator.normalizeCode(dto.getItemCode());
            String supplierSerialCode = normalizeSupplierSerialCode(dto);
            validateCodes(itemCode, supplierSerialCode);
            dto.setItemCode(itemCode);
            dto.setSupplierSerialCode(supplierSerialCode);
            if (!supplierSerialCodes.add(supplierSerialCode)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_duplicate_serial_code,
                        supplierSerialCode);
            }
            itemCodes.add(itemCode);
        }
        Map<String, Item> itemByCode = itemRepository
                .findByCompanyIdAndCodeIn(context.getCompanyId(), itemCodes).stream()
                .collect(Collectors.toMap(Item::getCode, Function.identity()));
        List<Serial> existing = serialRepository
                .findByCompanyIdAndNormalizedAnySerialCodeIn(
                        context.getCompanyId(), supplierSerialCodes);
        if (!existing.isEmpty()) {
            throw new BusinessException(ValidationCode.serial_validate_namespace_ambiguous,
                    supplierSerialCodes.stream().filter(code -> existing.stream().anyMatch(serial ->
                            code.equals(CodeValidator.normalizeCode(serial.getSerialCode()))
                                    || code.equals(CodeValidator.normalizeCode(
                                    serial.getSupplierSerialCode())))).findFirst().orElse(""));
        }
        // Cap mot dai ma noi bo cho ca file import; khong goi MD theo tung dong.
        java.util.Iterator<String> internalCodes = codeGenerationSupport
                .generate(context, imports.size()).iterator();
        List<Serial> masters = new ArrayList<>(imports.size());
        for (SerialDTO dto : imports) {
            Item item = itemByCode.get(dto.getItemCode());
            if (item == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_item, dto.getItemCode());
            }
            if (!SerialItemPolicy.usesSupplierSerial(item)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_system_item, dto.getItemCode());
            }
            masters.add(Serial.supplier(
                    context, item, internalCodes.next(), dto.getSupplierSerialCode()));
        }
        try {
            serialInventoryCustomRepository.insertSerials(context, masters);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ValidationCode.serial_validate_exists_code,
                    imports.getFirst().getSupplierSerialCode());
        }
        return ImportResult.success(masters.size());
    }

    /** Gan snapshot supplier vao GR; tai su dung master cu hoac tao master con thieu. */
    private ImportResult assignSupplierSerials(
            RequestContext context,
            ImportSerials request
    ) {
        // Vi du payload "  sup-001  " duoc chuan hoa thanh "SUP-001".
        // Ma "SUP 001" hoac "SUP@001" bi tu choi truoc khi ghi database.
        Long companyId = context.getCompanyId();
        Long headerId = request.getHeaderId();
        validateReceiptHeader(companyId, headerId);

        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                companyId, headerId);
        Map<Long, Item> itemById = transactionSupport.loadItems(companyId, transactions);
        Map<String, Item> itemByCode = itemById.values().stream()
                .collect(Collectors.toMap(Item::getCode, Function.identity()));
        List<SerialTransaction> allDrafts = reservationSupport.loadDrafts(companyId, headerId);
        Map<Long, Serial> serialById = serialRepository.findSerialsByHeaderId(companyId, headerId)
                .stream()
                .collect(Collectors.toMap(Serial::getId, Function.identity()));
        serialById.values().forEach(entityManager::detach);

        List<SerialDTO> imports = Optional.ofNullable(request.getSerials()).orElseGet(List::of);
        // Chuan hoa ma truoc moi truy van kiem tra trung de so sanh cung mot dang.
        Set<Long> transactionItemIds = transactions.stream()
                .map(InvTransaction::getItemId).collect(Collectors.toSet());
        validateAndNormalize(imports, itemByCode, transactionItemIds);
        validateQuantity(imports, itemByCode, itemById, transactions);
        replaceSupplierClaims(context, headerId, transactions, itemByCode, imports,
                allDrafts, serialById);
        return ImportResult.success(imports.size());
    }

    private void replaceSupplierClaims(
            RequestContext context,
            Long headerId,
            List<InvTransaction> transactions,
            Map<String, Item> itemByCode,
            List<SerialDTO> imports,
            List<SerialTransaction> allDrafts,
            Map<Long, Serial> currentById
    ) {
        Set<String> requestedCodes = imports.stream().map(SerialDTO::getSupplierSerialCode)
                .collect(Collectors.toSet());
        List<Serial> existingMatches = serialRepository
                .findByCompanyIdAndNormalizedAnySerialCodeIn(
                        context.getCompanyId(), requestedCodes);
        existingMatches.forEach(entityManager::detach);
        Map<String, Serial> requestedByCode = resolveExistingSupplierSerials(
                requestedCodes, existingMatches);
        List<SerialDTO> newImports = imports.stream()
                .filter(dto -> !requestedByCode.containsKey(dto.getSupplierSerialCode()))
                .toList();
        createMissingSupplierSerials(context, newImports, itemByCode, requestedByCode);
        List<Serial> currentSupplier = currentById.values().stream()
                .filter(serial -> com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType.SUPPLIER
                        .getValue().equals(serial.getSourceType()))
                .toList();
        Set<Long> currentIds = currentSupplier.stream().map(Serial::getId).collect(Collectors.toSet());
        Set<Long> currentTransactionIds = currentSupplier.stream()
                .map(Serial::getSourceTransactionId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, java.util.Queue<Serial>> requestedByItem = new LinkedHashMap<>();
        Map<Long, java.util.Queue<Serial>> requestedByTransaction = new LinkedHashMap<>();
        Map<Long, Item> itemById = itemByCode.values().stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));
        for (SerialDTO dto : imports) {
            Item item = itemByCode.get(dto.getItemCode());
            Serial serial = requestedByCode.get(dto.getSupplierSerialCode());
            if (serial == null || !Objects.equals(serial.getItemId(), item.getId())
                    || !com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType.SUPPLIER
                    .getValue().equals(serial.getSourceType())
                    || !SerialState.DRAFT.getValue().equals(serial.getState())
                    || (serial.getSourceTransactionId() != null
                    && !currentTransactionIds.contains(serial.getSourceTransactionId()))) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_master,
                        dto.getSupplierSerialCode());
            }
            if (dto.getTransactionCheckId() != null) {
                requestedByTransaction.computeIfAbsent(
                        dto.getTransactionCheckId(), ignored -> new java.util.ArrayDeque<>()).add(serial);
            } else {
                requestedByItem.computeIfAbsent(item.getId(), ignored -> new java.util.ArrayDeque<>())
                        .add(serial);
            }
        }

        List<SerialTransaction> supplierDrafts = allDrafts.stream()
                .filter(history -> currentIds.contains(history.getSerialId())).toList();
        if (!supplierDrafts.isEmpty()) {
            serialTransactionRepository.deleteByCompanyIdAndIdIn(context.getCompanyId(),
                    supplierDrafts.stream().map(SerialTransaction::getId).collect(Collectors.toSet()));
        }
        supplierSerialSupport.release(context, currentSupplier, headerId);
        Map<Long, Long> releasedVersionById = currentSupplier.stream()
                .collect(Collectors.toMap(Serial::getId,
                        serial -> Optional.ofNullable(serial.getVersion()).orElse(0L) + 1));
        requestedByCode.values().forEach(serial -> {
            Long releasedVersion = releasedVersionById.get(serial.getId());
            if (releasedVersion != null) {
                serial.setVersion(releasedVersion);
            }
        });

        List<Serial> claimed = new ArrayList<>();
        List<SerialTransaction> histories = new ArrayList<>();
        for (InvTransaction transaction : transactions.stream()
                .sorted(Comparator.comparing(InvTransaction::getId)).toList()) {
            Item item = itemById.get(transaction.getItemId());
            if (!SerialItemPolicy.usesSupplierSerial(item)) {
                continue;
            }
            int required = transactionSupport.requireQuantity(transaction.getQuantity());
            java.util.Queue<Serial> pool = requestedByTransaction.containsKey(transaction.getId())
                    ? requestedByTransaction.get(transaction.getId())
                    : requestedByItem.getOrDefault(item.getId(), new java.util.ArrayDeque<>());
            if (pool.size() < required) {
                throw new BusinessException(ValidationCode.serial_validate_import_not_enough_quantity,
                        required - pool.size(), item.getCode(), required, pool.size());
            }
            for (int index = 0; index < required; index++) {
                Serial serial = pool.remove();
                serial.setSourceTransactionId(transaction.getId());
                serial.setSourceTransactionCode(transaction.getCode());
                claimed.add(serial);
                histories.add(SerialTransaction.of(transaction, serial, SerialState.DRAFT.getValue()));
            }
        }
        int affected = serialInventoryCustomRepository.claimSupplierSerials(context, claimed);
        if (affected != claimed.size()) {
            throw new BusinessException(ValidationCode.serial_validate_import_concurrent_changed, headerId);
        }
        serialInventoryCustomRepository.insertSerialTransactions(context, histories);
    }

    /**
     * Mot ma chi duoc tro den mot master trong ca hai namespace. Neu ma supplier
     * trung serialCode cua master khac thi dung ngay, khong tu chon ban ghi.
     */
    private Map<String, Serial> resolveExistingSupplierSerials(
            Set<String> requestedCodes,
            List<Serial> existingMatches
    ) {
        Map<String, List<Serial>> matchesByCode = new HashMap<>();
        for (Serial serial : existingMatches) {
            String internalCode = CodeValidator.normalizeCode(serial.getSerialCode());
            String supplierCode = CodeValidator.normalizeCode(serial.getSupplierSerialCode());
            if (requestedCodes.contains(internalCode)) {
                matchesByCode.computeIfAbsent(internalCode, ignored -> new ArrayList<>())
                        .add(serial);
            }
            if (requestedCodes.contains(supplierCode)
                    && !Objects.equals(internalCode, supplierCode)) {
                matchesByCode.computeIfAbsent(supplierCode, ignored -> new ArrayList<>())
                        .add(serial);
            }
        }
        Map<String, Serial> result = new LinkedHashMap<>();
        for (String code : requestedCodes) {
            List<Serial> matches = matchesByCode.getOrDefault(code, List.of());
            List<Serial> supplierMatches = matches.stream()
                    .filter(serial -> code.equals(CodeValidator.normalizeCode(
                            serial.getSupplierSerialCode())))
                    .toList();
            boolean ambiguous = supplierMatches.size() > 1
                    || (supplierMatches.size() == 1 && matches.stream()
                    .anyMatch(serial -> !Objects.equals(
                            serial.getId(), supplierMatches.getFirst().getId())));
            if (ambiguous || (supplierMatches.isEmpty() && !matches.isEmpty())) {
                throw new BusinessException(
                        ValidationCode.serial_validate_namespace_ambiguous, code);
            }
            if (!supplierMatches.isEmpty()) {
                result.put(code, supplierMatches.getFirst());
            }
        }
        return result;
    }

    /** Tao cac master supplier moi cua tab Serial bang mot lan cap ma va mot batch. */
    private void createMissingSupplierSerials(
            RequestContext context,
            List<SerialDTO> newImports,
            Map<String, Item> itemByCode,
            Map<String, Serial> requestedByCode
    ) {
        if (newImports.isEmpty()) {
            return;
        }
        java.util.Iterator<String> generatedCodes = codeGenerationSupport
                .generate(context, newImports.size()).iterator();
        List<Serial> newMasters = new ArrayList<>(newImports.size());
        for (SerialDTO dto : newImports) {
            Serial master = Serial.supplier(
                    context,
                    itemByCode.get(dto.getItemCode()),
                    generatedCodes.next(),
                    dto.getSupplierSerialCode());
            newMasters.add(master);
            requestedByCode.put(dto.getSupplierSerialCode(), master);
        }
        try {
            serialInventoryCustomRepository.insertSerials(context, newMasters);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(
                    ValidationCode.serial_validate_exists_code,
                    newImports.getFirst().getSupplierSerialCode());
        }
    }

    private void validateCodes(String itemCode, String serialCode) {
        if (itemCode == null || itemCode.isBlank()) {
            throw new BusinessException(ValidationCode.serial_validate_import_required_item_code);
        }
        if (serialCode == null || serialCode.isBlank()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_required_serial_code, itemCode);
        }
        if (!CodeValidator.isValidCode(itemCode) || !CodeValidator.isValidCode(serialCode)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_invalid_serial_code, serialCode);
        }
    }

    private void validateReceiptHeader(Long companyId, Long headerId) {
        InvHeader header = headerRepository.findByCompanyIdAndId(companyId, headerId)
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_import_not_found_header,
                        headerId));
        boolean inbound = BusinessType.GR.getValue().equals(header.getTransaction())
                || TransactionType.ADJ_IN.getValue().equals(header.getTransaction());
        if (!inbound) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_invalid_header_type,
                    header.getTransaction());
        }
    }

    private void validateAndNormalize(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Set<Long> transactionItemIds
    ) {
        Set<String> importedCodes = new HashSet<>();
        for (SerialDTO dto : imports) {
            if (dto == null) {
                throw new BusinessException(ValidationCode.invalid_request);
            }
            String itemCode = CodeValidator.normalizeCode(dto.getItemCode());
            String serialCode = normalizeSupplierSerialCode(dto);
            if (itemCode == null || itemCode.isBlank()) {
                throw new BusinessException(ValidationCode.serial_validate_import_required_item_code);
            }
            if (serialCode == null || serialCode.isBlank()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_required_serial_code,
                        itemCode);
            }
            if (!CodeValidator.isValidCode(serialCode)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_invalid_serial_code,
                        serialCode);
            }
            dto.setItemCode(itemCode);
            dto.setSupplierSerialCode(serialCode);
            if (!importedCodes.add(serialCode)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_duplicate_serial_code,
                        serialCode);
            }
            Item item = itemByCode.get(itemCode);
            if (item == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_item,
                        itemCode);
            }
            if (!SerialItemPolicy.requiresSerial(item)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_item_not_required,
                        itemCode);
            }
            if (!SerialItemPolicy.usesSupplierSerial(item)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_system_item,
                        itemCode);
            }
            if (!transactionItemIds.contains(item.getId())) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_item_draft,
                        itemCode);
            }
        }
    }

    /**
     * supplierSerialCode la hop dong moi. serialCode duoc giu lam du phong cho UI cu
     * dang gui ma nha cung cap trong truong ma noi bo.
     */
    private String normalizeSupplierSerialCode(SerialDTO dto) {
        String supplierCode = CodeValidator.normalizeCode(dto.getSupplierSerialCode());
        if (supplierCode != null && !supplierCode.isBlank()) {
            return supplierCode;
        }
        return CodeValidator.normalizeCode(dto.getSerialCode());
    }

    private void validateQuantity(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, Item> itemById,
            List<InvTransaction> transactions
    ) {
        Map<Long, Long> importedByItem = imports.stream()
                .collect(Collectors.groupingBy(
                        dto -> itemByCode.get(dto.getItemCode()).getId(),
                        Collectors.counting()));
        Map<Long, Long> requiredByItem = new LinkedHashMap<>();
        for (InvTransaction transaction : transactions) {
            Item item = itemById.get(transaction.getItemId());
            if (item == null || !SerialItemPolicy.usesSupplierSerial(item)) {
                continue;
            }
            requiredByItem.merge(
                    transaction.getItemId(),
                    (long) transactionSupport.requireQuantity(transaction.getQuantity()),
                    Long::sum);
        }
        for (Map.Entry<Long, Long> entry : requiredByItem.entrySet()) {
            Item item = itemById.get(entry.getKey());
            long required = entry.getValue();
            long imported = importedByItem.getOrDefault(entry.getKey(), 0L);
            if (imported < required) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_enough_quantity,
                        required - imported, item.getCode(), required, imported);
            }
            if (imported > required) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_too_many_quantity,
                        imported - required, item.getCode(), required, imported);
            }
        }
    }

}
