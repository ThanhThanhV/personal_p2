package com.xdp.inv.serial.handler.import_data;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.StringUtils;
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
 * <p>Hien tai import gan mot anh chup day du ma supplier vao cac slot DRAFT cua
 * GR hoac ADJ-IN. Ma duoc trim, viet hoa va kiem tra ky tu hop le; payload thieu, thua, trung
 * hoac thay doi dong thoi deu bi tu choi.</p>
 *
 * <p>Khi import lai, ma cu duoc xoa bang batch roi tap ma moi duoc gan bang batch
 * trong cung transaction, cho phep hai slot doi cho ma ma khong va cham unique tam thoi.</p>
 */
@Component
@RequiredArgsConstructor
public class SerialImportHandler {

    private final SerialTransactionSupport transactionSupport;
    private final InvHeaderRepo headerRepository;
    private final SerialRepo serialRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final SerialReservationSupport reservationSupport;
    private final EntityManager entityManager;

    /**
     * Gan mot snapshot day du ma supplier cho cac slot DRAFT cua GR hoac ADJ-IN.
     *
     * <p>Vi du phieu co hai slot supplier thi payload phai co dung hai ma. Import
     * lai cho phep hai slot doi ma cho nhau vi tap ma cu duoc clear bang batch
     * truoc khi tap moi duoc gan, tat ca van trong cung transaction.</p>
     */
    public ImportResult importData(RequestContext context, ImportSerials request) {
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
        Map<Long, Long> itemIdByTransactionId = transactions.stream()
                .collect(Collectors.toMap(InvTransaction::getId, InvTransaction::getItemId));
        Map<Long, List<InvTransactionSerial>> draftsByItem = loadDraftsByItem(
                companyId, headerId, itemIdByTransactionId);
        Map<Long, Serial> serialById = serialRepository.findSerialsByHeaderId(companyId, headerId)
                .stream()
                .collect(Collectors.toMap(Serial::getId, Function.identity()));
        serialById.values().forEach(entityManager::detach);

        List<SerialDTO> imports = Optional.ofNullable(request.getSerials()).orElseGet(List::of);
        // Chuan hoa ma truoc moi truy van kiem tra trung de so sanh cung mot dang.
        validateAndNormalize(imports, itemByCode, draftsByItem);
        validateQuantity(imports, itemByCode, itemById, draftsByItem);
        checkExistingCodes(companyId, headerId, imports);

        List<Serial> serialsToUpdate = assignImports(imports, itemByCode, draftsByItem, serialById);
        try {
            // Clear va update deu co version de phat hien hai request import dong thoi.
            int cleared = serialInventoryCustomRepository.clearDraftSerialIdentities(
                    context, serialsToUpdate);
            if (cleared != serialsToUpdate.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_concurrent_changed,
                        headerId);
            }
            serialsToUpdate.forEach(serial -> serial.setVersion(
                    Optional.ofNullable(serial.getVersion()).orElse(0L) + 1));
            int updated = serialInventoryCustomRepository.updateDraftSerialIdentities(
                    context, serialsToUpdate);
            if (updated != serialsToUpdate.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_concurrent_changed,
                        headerId);
            }
        } catch (DataIntegrityViolationException exception) {
            String duplicateCode = imports.stream()
                    .map(SerialDTO::getSerialCode)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse("");
            throw new BusinessException(
                    ValidationCode.serial_validate_exists_code,
                    duplicateCode);
        }
        return ImportResult.success(imports.size());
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

    private Map<Long, List<InvTransactionSerial>> loadDraftsByItem(
            Long companyId,
            Long headerId,
            Map<Long, Long> itemIdByTransactionId
    ) {
        List<InvTransactionSerial> drafts = reservationSupport.loadDrafts(companyId, headerId);
        if (drafts.isEmpty()) {
            throw new BusinessException(ValidationCode.serial_validate_import_not_found_draft);
        }
        return drafts.stream()
                .sorted(Comparator.comparing(InvTransactionSerial::getId))
                .collect(Collectors.groupingBy(draft -> {
                    Long itemId = itemIdByTransactionId.get(draft.getTransactionId());
                    if (itemId == null) {
                        throw new BusinessException(
                                ValidationCode.serial_validate_import_not_found_transaction,
                                draft.getTransactionId());
                    }
                    return itemId;
                }, LinkedHashMap::new, Collectors.toList()));
    }

    private void validateAndNormalize(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, List<InvTransactionSerial>> draftsByItem
    ) {
        Set<String> importedCodes = new HashSet<>();
        for (SerialDTO dto : imports) {
            String itemCode = StringUtils.trim(dto.getItemCode());
            String serialCode = CodeValidator.normalizeCode(dto.getSerialCode());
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
            dto.setSerialCode(serialCode);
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
            if (!Boolean.TRUE.equals(item.getSerialRequired())) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_item_not_required,
                        itemCode);
            }
            if (Boolean.TRUE.equals(item.getSystemSerial())) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_system_item,
                        itemCode);
            }
            if (draftsByItem.getOrDefault(item.getId(), List.of()).isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_item_draft,
                        itemCode);
            }
        }
    }

    private void validateQuantity(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, Item> itemById,
            Map<Long, List<InvTransactionSerial>> draftsByItem
    ) {
        Map<Long, Long> importedByItem = imports.stream()
                .collect(Collectors.groupingBy(
                        dto -> itemByCode.get(dto.getItemCode()).getId(),
                        Collectors.counting()));
        for (Map.Entry<Long, List<InvTransactionSerial>> entry : draftsByItem.entrySet()) {
            Item item = itemById.get(entry.getKey());
            if (item == null || Boolean.TRUE.equals(item.getSystemSerial())) {
                continue;
            }
            long required = entry.getValue().size();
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

    private void checkExistingCodes(Long companyId, Long headerId, List<SerialDTO> imports) {
        Set<String> codes = imports.stream()
                .map(SerialDTO::getSerialCode)
                .filter(Objects::nonNull)
                .map(CodeValidator::normalizeCode)
                .collect(Collectors.toSet());
        if (codes.isEmpty()) {
            return;
        }
        Set<String> existingCodes = serialRepository.findExistingSerialCodes(
                companyId, headerId, codes.toArray(String[]::new), SerialState.DRAFT.getValue());
        if (!existingCodes.isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_exists_code,
                    existingCodes.iterator().next());
        }
    }

    private List<Serial> assignImports(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, List<InvTransactionSerial>> draftsByItem,
            Map<Long, Serial> serialById
    ) {
        Map<Long, Integer> indexByItem = new HashMap<>();
        List<Serial> result = new ArrayList<>(imports.size());
        for (SerialDTO dto : imports) {
            Item item = itemByCode.get(dto.getItemCode());
            int index = indexByItem.getOrDefault(item.getId(), 0);
            InvTransactionSerial draft = draftsByItem.get(item.getId()).get(index);
            Serial serial = serialById.get(draft.getSerialId());
            if (serial == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_master,
                        item.getCode());
            }
            serial.setSerialCode(dto.getSerialCode());
            serial.setSupplierSerialCode(dto.getSerialCode());
            result.add(serial);
            indexByItem.put(item.getId(), index + 1);
        }
        return result;
    }
}
