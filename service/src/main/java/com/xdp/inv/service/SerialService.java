/*
package com.xdp.inv.service;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.support.SequenceService;
import com.xdp.inv.dto.response.*;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo.AvailabilityRequest;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo.InventoryMove;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefTypeLot;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import jakarta.persistence.EntityManager;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class SerialService {

    private final InvTransactionRepo transactionRepository;
    private final SerialRepo serialRepository;
    private final InvTransactionSerialRepo transactionSerialRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final SequenceService sequenceService;
    private static final String SERIAL_PREFIX = "serial_";
    private final ItemRepo itemRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final InvHeaderRepo invHeaderRepo;
    private final EntityManager entityManager;

    private record SerialPosition(
            Long itemId,
            Long lotId,
            Long siteId,
            Long warehouseId,
            Long locationId
    ) {
    }

    private record TransferLotPair(LotTransaction source, LotTransaction target) {
    }


    @Transactional(readOnly = true)
    public Page<SerialSummaryResponse> search(RequestContext context, SerialFilter filter, Pageable pageable) {

        return serialRepository.search(
                context.getCompanyId(),
                filter.getKeyword(),
                filter.getState(),
                pageable);
    }

    @Transactional(readOnly = true)
    public Page<SerialByHeaderResponse> searchByHeader(RequestContext context, SerialFilter filter, Pageable pageable) {

        return serialRepository.searchByHeader(
                context.getCompanyId(),
                filter.getKeyword(),
                filter.getTransactionIds(),
                filter.getHeaderId(),
                pageable);
    }

    @Transactional(readOnly = true)
    public SerialDetailsResponse serialDetails(RequestContext context, Long serialId) {
        SerialDetailsResponse response = new SerialDetailsResponse();
        SerialInventory inventory = serialInventoryRepository
                .findByCompanyIdAndSerialId(context.getCompanyId(), serialId).orElse(new SerialInventory());
        response.setInventory(inventory);
        List<InvTransactionSerialResponse> transactionSerials = transactionSerialRepository
                .getTransactionBySerialId(context.getCompanyId(), serialId);
        response.setTransactionSerials(transactionSerials);
        return response;
    }

    @Transactional
    public void createReceiptSerialDraft(RequestContext context, Long headerId) {
        log.info("process create serial receipt draft");
        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<Serial> wmsSerials = new ArrayList<>();
        List<InvTransactionSerial> wmsTransactionSerials = new ArrayList<>();

        // Tao serial cho tung giao dich
        createSerialsAndTransactions(context, headerId, transactions, wmsSerials, wmsTransactionSerials);

        // Luu serial
        if (!wmsSerials.isEmpty()) {
            serialInventoryCustomRepository.insertSerials(context, wmsSerials);
        }

        // Luu lich su serial
        if (!wmsTransactionSerials.isEmpty()) {
            serialInventoryCustomRepository.insertTransactionSerials(
                    context, wmsTransactionSerials);
        }
    }

    @Transactional
    public void updateReceiptSerialDraft(RequestContext context, Long headerId) {
        log.info("process update serial receipt draft");

        List<Serial> wmsSerials = new ArrayList<>();
        List<InvTransactionSerial> wmsTransactionSerials = new ArrayList<>();

        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        Set<Long> addIds = new HashSet<>();
        Set<Long> deleteIds = new HashSet<>();
        Set<Long> existingIds = new HashSet<>();

        calculateTransactionDiff(context, headerId, transactions, addIds, deleteIds, existingIds);

        if (!addIds.isEmpty()) {
            processAddSerialByNewTransactions(context, headerId, transactions, wmsSerials, wmsTransactionSerials, addIds);
        }

        if (!deleteIds.isEmpty()) {
            processDeleteSerialByTransaction(context, deleteIds);
        }

        if (!existingIds.isEmpty()) {
            processUpdateSerialTransaction(context, headerId, wmsSerials, wmsTransactionSerials, existingIds);
        }

        // Luu serial
        if (!wmsSerials.isEmpty()) {
            serialInventoryCustomRepository.insertSerials(context, wmsSerials);
        }

        // Luu lich su serial
        if (!wmsTransactionSerials.isEmpty()) {
            serialInventoryCustomRepository.insertTransactionSerials(
                    context, wmsTransactionSerials);
        }

    }

    @Transactional
    public void confirmReceiptSerialApproved(RequestContext context, Long headerId) {
        log.info("process create serial receipt approved");
        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);
        if (transactions.isEmpty()) {
            return;
        }
        Map<Long, Item> itemById = loadItems(context.getCompanyId(), transactions);
        Set<Long> transactionIds = transactions.stream()
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());
        Map<Long, List<Serial>> draftSerialsByTransaction = serialRepository
                .findByCompanyIdAndSourceTransactionIdInAndState(
                        context.getCompanyId(), transactionIds, SerialState.DRAFT.getValue())
                .stream()
                .collect(Collectors.groupingBy(Serial::getSourceTransactionId));
        Map<Long, List<InvTransactionSerial>> draftHistoriesByTransaction =
                transactionSerialRepository.findByCompanyIdAndTransactionIdInAndState(
                                context.getCompanyId(), transactionIds,
                                SerialState.DRAFT.getValue())
                .stream()
                .collect(Collectors.groupingBy(InvTransactionSerial::getTransactionId));
        draftSerialsByTransaction.values().stream()
                .flatMap(Collection::stream)
                .forEach(entityManager::detach);
        draftHistoriesByTransaction.values().stream()
                .flatMap(Collection::stream)
                .forEach(entityManager::detach);
        int generatedCodeQuantity = transactions.stream()
                .filter(transaction -> {
                    Item item = requireItem(transaction, itemById);
                    return Boolean.TRUE.equals(item.getSerialRequired())
                            && Boolean.TRUE.equals(item.getSystemSerial());
                })
                .mapToInt(transaction -> draftSerialsByTransaction
                        .getOrDefault(transaction.getId(), List.of()).size())
                .sum();
        Iterator<String> generatedCodes = sequenceService.nextSerialCodes(
                context.getCompanyId(), SERIAL_PREFIX, generatedCodeQuantity).iterator();

        List<Serial> wmsSerials = new ArrayList<>();
        List<InvTransactionSerial> wmsTransactionSerials = new ArrayList<>();
        List<SerialInventory> wmsSerialInventorys = new ArrayList<>();

        for (InvTransaction transaction : transactions) {

            Item item = requireItem(transaction, itemById);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            List<Serial> serialsDraft = draftSerialsByTransaction.getOrDefault(
                    transaction.getId(), List.of());

            if (serialsDraft.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_transaction,
                        transaction.getId());
            }

            List<InvTransactionSerial> wmsTransactionSerialsDraft =
                    draftHistoriesByTransaction.getOrDefault(transaction.getId(), List.of());

            if (wmsTransactionSerialsDraft.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_transaction_history,
                        transaction.getId());
            }

            // Cap nhat serial va tao ton serial
            for (Serial serial : serialsDraft) {
                if (Boolean.TRUE.equals(item.getSystemSerial())) {
                    serial.setSerialCode(generatedCodes.next());
                } else if (serial.getSerialCode() == null || serial.getSerialCode().isBlank()) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_receipt_supplier_code_required,
                            item.getCode());
                }
                serial.setState(SerialState.ACTIVE.getValue());
                wmsSerials.add(serial);

                SerialInventory wmsSerialInventory = createSerialInventory(context, transaction, serial);
                wmsSerialInventorys.add(wmsSerialInventory);
            }

            // Cap nhat lich su giao dich serial
            for (InvTransactionSerial transactionSerial : wmsTransactionSerialsDraft) {
                transactionSerial.setSiteId(transaction.getSiteId());
                transactionSerial.setWarehouseId(transaction.getWarehouseId());
                transactionSerial.setLocationId(transaction.getLocationId());
                transactionSerial.setLotId(transaction.getLotId());
                transactionSerial.setState(SerialState.ACTIVE.getValue());
                wmsTransactionSerials.add(transactionSerial);
            }
        }

        // Luu serial
        if (!wmsSerials.isEmpty()) {
            try {
                int updated = serialInventoryCustomRepository.activateSerials(context, wmsSerials);
                if (updated != wmsSerials.size()) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_receipt_concurrent_changed,
                            headerId);
                }
            } catch (DataIntegrityViolationException exception) {
                throw new BusinessException(
                        ValidationCode.serial_validate_exists_code,
                        wmsSerials.getFirst().getSerialCode());
            }
        }
        // Luu lich su serial
        if (!wmsTransactionSerials.isEmpty()) {
            int updated = serialInventoryCustomRepository.activateTransactionSerials(
                    context, wmsTransactionSerials);
            if (updated != wmsTransactionSerials.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_transaction_history,
                        headerId);
            }
        }
        // Luu ton serial
        if (!wmsSerialInventorys.isEmpty()) {
            serialInventoryCustomRepository.insertInventories(context, wmsSerialInventorys);
        }
    }

    @Transactional
    public void createIssueSerialDraft(RequestContext context, Long headerId) {
        log.info("process create serial issue draft");

        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);
        Map<Long, Item> itemById = loadItems(context.getCompanyId(), transactions);
        Map<Long, List<SerialInventory>> inventoriesByTransaction =
                selectAvailableInventoriesByTransaction(context, transactions, itemById);

        List<InvTransactionSerial> issueTransactionSerials = new ArrayList<>();

        for (InvTransaction transaction : transactions) {

            Item item = requireItem(transaction, itemById);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            List<SerialInventory> selectedInventories = inventoriesByTransaction.getOrDefault(
                    transaction.getId(), List.of());

            for (SerialInventory inventory : selectedInventories) {
                issueTransactionSerials.add(createIssueTransactionSerial(
                        inventory, transaction, SerialState.DRAFT.getValue()));
            }
        }

        if (!issueTransactionSerials.isEmpty()) {
            insertTransactionSerials(
                    context, issueTransactionSerials, SerialState.DRAFT.getValue());
        }
    }

    @Transactional
    public void updateIssueSerialDraft(RequestContext context, Long headerId) {
        // Xoa lich su serial nhap cu
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
        // Tao lich su serial nhap moi
        createIssueSerialDraft(context, headerId);
    }

    @Transactional
    public void createIssueSerialApproved(RequestContext context, Long headerId) {
        log.info("process create serial issue approved");

        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);
        Map<Long, Item> itemById = loadItems(context.getCompanyId(), transactions);

        List<InvTransactionSerial> issueTransactionSerialsToSave = new ArrayList<>();
        List<SerialInventory> inventoriesToDel = new ArrayList<>();

        // Xoa reservation nhap cu mot lan truoc khi chon lai serial.
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
        Map<Long, List<SerialInventory>> inventoriesByTransaction =
                selectAvailableInventoriesByTransaction(context, transactions, itemById);

        for (InvTransaction transaction : transactions) {

            Item item = requireItem(transaction, itemById);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            List<SerialInventory> selectedInventories = inventoriesByTransaction.getOrDefault(
                    transaction.getId(), List.of());

            for (SerialInventory inventory : selectedInventories) {
                issueTransactionSerialsToSave.add(createIssueTransactionSerial(
                        inventory, transaction, SerialState.ACTIVE.getValue()));
            }

            // Xoa ton serial
            inventoriesToDel.addAll(selectedInventories);
        }

        if (!inventoriesToDel.isEmpty()
                && serialInventoryCustomRepository.deleteAvailableAtPositions(
                context, inventoriesToDel) != inventoriesToDel.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_inventory_position_changed,
                    inventoriesToDel.getFirst().getSerialId());
        }
        if (!issueTransactionSerialsToSave.isEmpty()) {
            serialInventoryCustomRepository.insertTransactionSerials(
                    context, issueTransactionSerialsToSave);
        }
    }

    @Transactional
    public void createTransferSerialDraft(RequestContext context, Long headerId) {
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
        createTransferTransactionSerialByState(context, headerId, SerialState.DRAFT.getValue());
    }

    @Transactional
    public void createTransferSerialApproved(RequestContext context, Long headerId) {
        if (!transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, SerialState.ACTIVE.getValue()).isEmpty()) {
            log.info("Skip duplicate transfer serial approval for headerId {}", headerId);
            return;
        }
        // Xoa lich su serial nhap cu
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
        createTransferTransactionSerialByState(context, headerId, SerialState.ACTIVE.getValue());
    }

    @Transactional
    public void updateTransferSerialDraft(RequestContext context, Long headerId) {
        createTransferSerialDraft(context, headerId);
    }

    @Transactional
    public void cancelTransferSerialDraft(RequestContext context, Long headerId) {
        cancelSerialDraft(context, headerId, BusinessType.TRANSFER.getValue());
    }

    @Transactional
    public void cancelSerialDraft(RequestContext context, Long headerId, String transactionType) {
        List<InvTransactionSerial> drafts = transactionSerialRepository
                .findByCompanyIdAndHeaderIdAndState(
                        context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
        if (drafts.isEmpty()) {
            return;
        }
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
        if (BusinessType.GR.getValue().equalsIgnoreCase(transactionType)) {
            Set<Long> serialIds = drafts.stream()
                    .map(InvTransactionSerial::getSerialId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (!serialIds.isEmpty()) {
                serialRepository.deleteByCompanyIdAndIdIn(
                        context.getCompanyId(), serialIds);
            }
        }
    }

    @Transactional
    public void reverseDocumentCancelSerials(
            RequestContext context,
            List<InvHeaderDTO> cancelHeaders,
            String transactionType
    ) {
        boolean cancelReceipt = BusinessType.GR.getValue().equalsIgnoreCase(transactionType);
        boolean cancelIssue = BusinessType.GI.getValue().equalsIgnoreCase(transactionType);
        if (!cancelReceipt && !cancelIssue) {
            throw new BusinessException(
                    ValidationCode.serial_validate_cancel_invalid_transaction_type,
                    transactionType);
        }
        Long companyId = context.getCompanyId();
        Map<Long, InvHeaderDTO> cancelHeaderById = new LinkedHashMap<>();
        Set<String> sourceCodes = new HashSet<>();
        for (InvHeaderDTO cancelHeader : cancelHeaders) {
            if (cancelHeader == null || cancelHeader.getId() == null
                    || cancelHeader.getRefCode() == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_not_found_source_header,
                        cancelHeader == null ? "" : cancelHeader.getRefCode());
            }
            cancelHeaderById.put(cancelHeader.getId(), cancelHeader);
            sourceCodes.add(cancelHeader.getRefCode());
        }

        Map<String, InvHeader> sourceHeaderByCode = invHeaderRepo
                .findAllByCompanyIdAndCodeIn(companyId, sourceCodes)
                .stream()
                .collect(Collectors.toMap(InvHeader::getCode, Function.identity()));
        Map<Long, Long> sourceHeaderIdByCancelHeaderId = new HashMap<>();
        for (InvHeaderDTO cancelHeader : cancelHeaderById.values()) {
            InvHeader sourceHeader = sourceHeaderByCode.get(cancelHeader.getRefCode());
            if (sourceHeader == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_not_found_source_header,
                        cancelHeader.getRefCode());
            }
            sourceHeaderIdByCancelHeaderId.put(cancelHeader.getId(), sourceHeader.getId());
        }

        Set<Long> sourceHeaderIds = new HashSet<>(sourceHeaderIdByCancelHeaderId.values());
        List<InvTransaction> sourceTransactions = transactionRepository
                .findByCompanyIdAndInvHeaderIdIn(companyId, sourceHeaderIds);
        Map<Long, List<InvTransaction>> sourceTransactionsByHeader = sourceTransactions.stream()
                .collect(Collectors.groupingBy(InvTransaction::getInvHeaderId));
        Set<Long> itemIds = sourceTransactions.stream()
                .map(InvTransaction::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Item> itemById = itemRepo.findAllByCompanyIdAndIdIn(companyId, itemIds)
                .stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));

        List<InvTransactionSerial> sourceSerials = transactionSerialRepository
                .findByCompanyIdAndHeaderIdInAndState(
                        companyId, sourceHeaderIds, SerialState.ACTIVE.getValue());
        Map<Long, List<InvTransactionSerial>> sourceSerialsByHeader = sourceSerials.stream()
                .collect(Collectors.groupingBy(InvTransactionSerial::getHeaderId));
        for (Long sourceHeaderId : sourceHeaderIds) {
            validateCancellationSerialHistory(
                    sourceTransactionsByHeader.getOrDefault(sourceHeaderId, List.of()),
                    itemById,
                    sourceSerialsByHeader.getOrDefault(sourceHeaderId, List.of()));
        }
        if (sourceSerials.isEmpty()) {
            return;
        }

        Set<Long> sourceSerialIds = sourceSerials.stream()
                .map(InvTransactionSerial::getSerialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        long activeSerialCount = serialRepository.countByCompanyIdAndIdInAndState(
                companyId, sourceSerialIds, SerialState.ACTIVE.getValue());
        if (sourceSerialIds.size() != sourceSerials.size()
                || activeSerialCount != sourceSerialIds.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_cancel_not_found_master);
        }

        Set<Long> cancelHeaderIds = cancelHeaderById.keySet();
        Map<Long, Map<Long, InvTransaction>> cancelTransactionsByHeader = transactionRepository
                .findByCompanyIdAndInvHeaderIdIn(companyId, cancelHeaderIds)
                .stream()
                .filter(transaction -> transaction.getRefId() != null)
                .collect(Collectors.groupingBy(
                        InvTransaction::getInvHeaderId,
                        Collectors.toMap(InvTransaction::getRefId, Function.identity())));
        Map<Long, SerialInventory> inventoryBySerialId = serialInventoryRepository
                .findByCompanyIdAndSerialIdIn(companyId, sourceSerialIds)
                .stream()
                .collect(Collectors.toMap(SerialInventory::getSerialId, Function.identity()));

        List<InvTransactionSerial> reverseHistories = new ArrayList<>(sourceSerials.size());
        List<SerialInventory> inventoriesToSave = new ArrayList<>();
        List<SerialInventory> inventoriesToDelete = new ArrayList<>();
        Set<Long> cancelledReceiptSerialIds = new HashSet<>();

        for (InvHeaderDTO cancelHeader : cancelHeaderById.values()) {
            Long sourceHeaderId = sourceHeaderIdByCancelHeaderId.get(cancelHeader.getId());
            Map<Long, InvTransaction> cancelTransactionBySourceId =
                    cancelTransactionsByHeader.getOrDefault(cancelHeader.getId(), Map.of());
            for (InvTransactionSerial sourceSerial :
                    sourceSerialsByHeader.getOrDefault(sourceHeaderId, List.of())) {
                InvTransaction cancelTransaction = cancelTransactionBySourceId.get(
                        sourceSerial.getTransactionId());
                if (cancelTransaction == null) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_transaction,
                            sourceSerial.getTransactionId());
                }
                SerialInventory currentInventory = inventoryBySerialId.get(sourceSerial.getSerialId());

                if (cancelReceipt) {
                    if (currentInventory == null) {
                        throw new BusinessException(
                                ValidationCode.serial_validate_cancel_not_found_inventory,
                                sourceSerial.getSerialId(), transactionType);
                    }
                    validateSerialPosition(currentInventory, sourceSerial);
                    inventoriesToDelete.add(currentInventory);
                    cancelledReceiptSerialIds.add(sourceSerial.getSerialId());
                } else {
                    if (currentInventory != null) {
                        throw new BusinessException(
                                ValidationCode.serial_validate_cancel_inventory_exists,
                                sourceSerial.getSerialId());
                    }
                    inventoriesToSave.add(createRestoredSerialInventory(context, sourceSerial));
                }
                reverseHistories.add(createCancelTransactionSerial(
                        sourceSerial, cancelHeader.getId(), cancelTransaction.getId()));
            }
        }

        if (!inventoriesToDelete.isEmpty()
                && serialInventoryCustomRepository.deleteAvailableAtPositions(
                context, inventoriesToDelete) != inventoriesToDelete.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_inventory_position_changed,
                    inventoriesToDelete.getFirst().getSerialId());
        }
        if (!inventoriesToSave.isEmpty()) {
            try {
                serialInventoryCustomRepository.insertInventories(context, inventoriesToSave);
            } catch (DataIntegrityViolationException exception) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_inventory_exists,
                        inventoriesToSave.getFirst().getSerialId());
            }
        }
        if (!cancelledReceiptSerialIds.isEmpty()) {
            int updated = serialRepository.updateStateByCompanyIdAndIds(
                    companyId, cancelledReceiptSerialIds,
                    SerialState.ACTIVE.getValue(),
                    SerialState.CANCELLED.getValue());
            if (updated != cancelledReceiptSerialIds.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_not_found_master);
            }
        }
        if (!reverseHistories.isEmpty()) {
            serialInventoryCustomRepository.insertTransactionSerials(context, reverseHistories);
        }
    }

    @Transactional
    public ImportResult importData(RequestContext context, ImportSerials importSerials) {

        Long companyId = context.getCompanyId();
        Long headerId = importSerials.getHeaderId();

        validateReceiptHeader(companyId, headerId);

        List<InvTransaction> transactions = getTransactions(companyId, headerId);

        Map<Long, Item> itemById = loadItems(companyId, transactions);
        Map<String, Item> itemByCode = mapItemByCode(itemById);
        Map<Long, Long> itemIdByTransactionId = mapTransactionItem(transactions);

        Map<Long, List<InvTransactionSerial>> serialsByItem = loadDraftSerials(companyId, headerId, itemIdByTransactionId);

        Map<Long, Serial> serialById = loadSerials(companyId, headerId);
        serialById.values().forEach(entityManager::detach);

        List<SerialDTO> imports = Optional.ofNullable(importSerials.getSerials())
                .orElseGet(List::of);

        validateImport(imports, itemByCode, serialsByItem);

        validateSerialQuantity(imports, itemByCode, itemById, serialsByItem);

        checkExistingSerials(companyId, headerId, imports);

        try {
            List<Serial> serialsToUpdate = updateSerials(
                    imports, itemByCode, serialsByItem, serialById);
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
                    .map(String::trim)
                    .findFirst()
                    .orElse("");
            throw new BusinessException(
                    ValidationCode.serial_validate_exists_code,
                    duplicateCode);
        }

        return ImportResult.success(imports.size());
    }

    private void validateReceiptHeader(Long companyId, Long headerId) {

        InvHeader header = invHeaderRepo.findByCompanyIdAndId(companyId, headerId)
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_import_not_found_header,
                        headerId));

        if (!BusinessType.GR.getValue().equals(header.getTransaction())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_invalid_header_type,
                    header.getTransaction());
        }
    }

    private Map<Long, Item> loadItems(Long companyId, List<InvTransaction> transactions) {
        Set<Long> itemIds = transactions.stream()
                .map(InvTransaction::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (itemIds.isEmpty()) {
            return Map.of();
        }

        return itemRepo.findAllByCompanyIdAndIdIn(companyId, itemIds)
                .stream()
                .collect(Collectors.toMap(
                        Item::getId,
                        Function.identity()
                ));
    }

    private Map<String, Item> mapItemByCode(Map<Long, Item> itemById) {

        return itemById.values()
                .stream()
                .collect(Collectors.toMap(
                        Item::getCode,
                        Function.identity()
                ));
    }

    private Map<Long, Long> mapTransactionItem(
            List<InvTransaction> transactions
    ) {
        return transactions.stream()
                .collect(Collectors.toMap(
                        InvTransaction::getId,
                        InvTransaction::getItemId
                ));
    }

    private Map<Long, List<InvTransactionSerial>> loadDraftSerials(
            Long companyId,
            Long headerId,
            Map<Long, Long> itemIdByTransactionId
    ) {
        List<InvTransactionSerial> transactionSerials =
                transactionSerialRepository
                        .findByCompanyIdAndHeaderIdAndState(
                                companyId,
                                headerId,
                                SerialState.DRAFT.getValue()
                        );

        if (transactionSerials.isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_not_found_draft);
        }

        return transactionSerials.stream()
                .sorted(Comparator.comparing(InvTransactionSerial::getId))
                .collect(Collectors.groupingBy(
                        ts -> {
                            Long itemId = itemIdByTransactionId.get(ts.getTransactionId());

                            if (itemId == null) {
                                throw new BusinessException(
                                        ValidationCode.serial_validate_import_not_found_transaction,
                                        ts.getTransactionId());
                            }

                            return itemId;
                        },
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
    }

    private Map<Long, Serial> loadSerials(
            Long companyId,
            Long headerId
    ) {
        return serialRepository.findSerialsByHeaderId(companyId, headerId)
                .stream()
                .collect(Collectors.toMap(
                        Serial::getId,
                        Function.identity()
                ));
    }

    private void validateSerialQuantity(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, Item> itemById,
            Map<Long, List<InvTransactionSerial>> serialsByItem
    ) {
        Map<Long, Long> importCountByItem = imports.stream()
                .collect(Collectors.groupingBy(
                        dto -> itemByCode
                                .get(dto.getItemCode().trim())
                                .getId(),
                        Collectors.counting()
                ));

        for (Map.Entry<Long, List<InvTransactionSerial>> entry
                : serialsByItem.entrySet()) {

            Long itemId = entry.getKey();
            Item item = itemById.get(itemId);

            if (item == null || Boolean.TRUE.equals(item.getSystemSerial())) {
                continue;
            }

            long required = entry.getValue().size();
            long imported = importCountByItem.getOrDefault(itemId, 0L);

            if (imported < required) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_enough_quantity,
                        required - imported,
                        item.getCode(),
                        required,
                        imported);
            }
            if (imported > required) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_too_many_quantity,
                        imported - required,
                        item.getCode(),
                        required,
                        imported);
            }
        }
    }

    private List<Serial> updateSerials(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, List<InvTransactionSerial>> serialsByItem,
            Map<Long, Serial> serialById
    ) {
        Map<Long, Integer> indexByItem = new HashMap<>();
        List<Serial> serialsToUpdate = new ArrayList<>(imports.size());

        for (SerialDTO dto : imports) {

            String itemCode = dto.getItemCode().trim();
            String serialCode = dto.getSerialCode().trim();

            Item item = itemByCode.get(itemCode);

            List<InvTransactionSerial> draftSerials = serialsByItem.get(item.getId());

            int index = indexByItem.getOrDefault(item.getId(), 0);

            InvTransactionSerial transactionSerial = draftSerials.get(index);

            Serial serial = serialById.get(transactionSerial.getSerialId());

            if (serial == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_master,
                        itemCode);
            }

            // serialCode la dinh danh chinh cho ca serial he thong va nha cung cap.
            serial.setSerialCode(serialCode);
            serial.setSupplierSerialCode(serialCode);
            serialsToUpdate.add(serial);

            indexByItem.put(item.getId(), index + 1);
        }
        return serialsToUpdate;
    }

    private void validateImport(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, List<InvTransactionSerial>> serialsByItem
    ) {
        Set<String> importedCodes = new HashSet<>();

        for (SerialDTO dto : imports) {

            String itemCode = StringUtils.trim(dto.getItemCode());
            String serialCode = CodeValidator.normalizeCode(dto.getSerialCode());

            if (itemCode == null || itemCode.isBlank()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_required_item_code);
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

            List<InvTransactionSerial> draftSerials =
                    serialsByItem.get(item.getId());

            if (draftSerials == null || draftSerials.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_item_draft,
                        itemCode);
            }
        }
    }

    private void checkExistingSerials(
            Long companyId,
            Long headerId,
            List<SerialDTO> imports
    ) {
        Set<String> importedSerialCodes = imports.stream()
                .map(SerialDTO::getSerialCode)
                .filter(Objects::nonNull)
                .map(CodeValidator::normalizeCode)
                .collect(Collectors.toSet());

        if (importedSerialCodes.isEmpty()) {
            return;
        }

        Set<String> existingSerialCodes =
                serialRepository.findExistingSerialCodes(
                        companyId,
                        headerId,
                        importedSerialCodes.toArray(String[]::new),
                        SerialState.DRAFT.getValue()
                );

        if (!existingSerialCodes.isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_exists_code,
                    existingSerialCodes.iterator().next());
        }
    }

    private InvTransactionSerial createTransferTransactionSerial(SerialInventory inventory,
                                                                    LotTransaction source,
                                                                    LotTransaction target,
                                                                    Long headerId,
                                                                    String state) {
        InvTransactionSerial transferTransactionSerial = new InvTransactionSerial();
        transferTransactionSerial.setId(SnowflakeId.getInstance().nextId());
        transferTransactionSerial.setState(state);
        transferTransactionSerial.setCompanyId(inventory.getCompanyId());
        transferTransactionSerial.setItemId(inventory.getItemId());
        transferTransactionSerial.setHeaderId(headerId);
        transferTransactionSerial.setTransactionId(source.getInvTransactionId());
        transferTransactionSerial.setQuantity(BigDecimal.ONE);
        transferTransactionSerial.setSerialId(inventory.getSerialId());
        // Nguon
        transferTransactionSerial.setSiteId(source.getSiteId());
        transferTransactionSerial.setWarehouseId(source.getWarehouseId());
        transferTransactionSerial.setLocationId(source.getLocationId());
        transferTransactionSerial.setLotId(normalizeLotId(source.getLotId()));
        // Dich
        transferTransactionSerial.setToSiteId(target.getSiteId());
        transferTransactionSerial.setToWarehouseId(target.getWarehouseId());
        transferTransactionSerial.setToLocationId(target.getLocationId());
        transferTransactionSerial.setToLotId(normalizeLotId(target.getLotId()));
        return transferTransactionSerial;
    }

    private Map<Long, List<SerialInventory>> selectAvailableInventoriesByTransaction(
            RequestContext context,
            List<InvTransaction> transactions,
            Map<Long, Item> itemById
    ) {
        Set<Long> serialTransactionIds = transactions.stream()
                .filter(transaction -> Boolean.TRUE.equals(
                        requireItem(transaction, itemById).getSerialRequired()))
                .map(InvTransaction::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (serialTransactionIds.isEmpty()) {
            return Map.of();
        }

        List<LotTransaction> lotTransactions = lotTransactionRepo
                .findAllByCompanyIdAndInvTransactionIdIn(
                        context.getCompanyId(), serialTransactionIds)
                .stream()
                .sorted(Comparator.comparing(LotTransaction::getId))
                .toList();
        Map<Long, List<LotTransaction>> lotsByTransaction = lotTransactions.stream()
                .collect(Collectors.groupingBy(LotTransaction::getInvTransactionId));
        for (Long transactionId : serialTransactionIds) {
            if (lotsByTransaction.getOrDefault(transactionId, List.of()).isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_lot_transaction,
                        transactionId);
            }
        }

        Map<Long, List<SerialInventory>> inventoriesByLot =
                allocateAvailableInventories(context, lotTransactions);
        Map<Long, List<SerialInventory>> result = new HashMap<>();
        for (InvTransaction transaction : transactions) {
            if (!serialTransactionIds.contains(transaction.getId())) {
                continue;
            }
            List<SerialInventory> selected = lotsByTransaction.get(transaction.getId()).stream()
                    .flatMap(lot -> inventoriesByLot.getOrDefault(lot.getId(), List.of()).stream())
                    .toList();
            int expected = getSerialQuantity(transaction.getQuantity());
            if (selected.size() < expected) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_enough_inventory,
                        expected, selected.size());
            }
            result.put(transaction.getId(), selected);
        }
        return result;
    }

    private Map<Long, List<SerialInventory>> allocateAvailableInventories(
            RequestContext context,
            List<LotTransaction> lotTransactions
    ) {
        if (lotTransactions.isEmpty()) {
            return Map.of();
        }
        Map<SerialPosition, Integer> quantityByPosition = new LinkedHashMap<>();
        for (LotTransaction lotTransaction : lotTransactions) {
            SerialPosition position = serialPosition(lotTransaction);
            quantityByPosition.merge(
                    position, getSerialQuantity(lotTransaction.getQuantity()), Integer::sum);
        }
        List<AvailabilityRequest> requests = quantityByPosition.entrySet().stream()
                .map(entry -> new AvailabilityRequest(
                        entry.getKey().itemId(),
                        entry.getKey().lotId(),
                        entry.getKey().siteId(),
                        entry.getKey().warehouseId(),
                        entry.getKey().locationId(),
                        entry.getValue()))
                .toList();
        Map<SerialPosition, ArrayDeque<SerialInventory>> inventoryByPosition =
                serialInventoryCustomRepository.findAvailableInventories(context, requests)
                        .stream()
                        .sorted(Comparator.comparing(SerialInventory::getId))
                        .collect(Collectors.groupingBy(
                                this::serialPosition,
                                Collectors.toCollection(ArrayDeque::new)));

        Map<Long, List<SerialInventory>> result = new HashMap<>();
        for (LotTransaction lotTransaction : lotTransactions) {
            int expected = getSerialQuantity(lotTransaction.getQuantity());
            Deque<SerialInventory> available = inventoryByPosition.getOrDefault(
                    serialPosition(lotTransaction), new ArrayDeque<>());
            List<SerialInventory> selected = new ArrayList<>(expected);
            while (selected.size() < expected && !available.isEmpty()) {
                selected.add(available.removeFirst());
            }
            if (selected.size() != expected) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_enough_inventory,
                        expected, selected.size());
            }
            result.put(lotTransaction.getId(), selected);
        }
        return result;
    }

    private SerialPosition serialPosition(LotTransaction lotTransaction) {
        return new SerialPosition(
                lotTransaction.getItemId(),
                normalizeLotId(lotTransaction.getLotId()),
                lotTransaction.getSiteId(),
                lotTransaction.getWarehouseId(),
                lotTransaction.getLocationId());
    }

    private SerialPosition serialPosition(SerialInventory inventory) {
        return new SerialPosition(
                inventory.getItemId(),
                normalizeLotId(inventory.getLotId()),
                inventory.getSiteId(),
                inventory.getWarehouseId(),
                inventory.getLocationId());
    }

    private InvTransactionSerial createIssueTransactionSerial(SerialInventory inventory,
                                                                 InvTransaction transaction, String state) {
        InvTransactionSerial transactionSerial = new InvTransactionSerial();
        transactionSerial.setId(SnowflakeId.getInstance().nextId());
        transactionSerial.setItemId(transaction.getItemId());
        transactionSerial.setTransactionId(transaction.getId());
        transactionSerial.setHeaderId(transaction.getInvHeaderId());
        transactionSerial.setSiteId(inventory.getSiteId());
        transactionSerial.setWarehouseId(inventory.getWarehouseId());
        transactionSerial.setLocationId(inventory.getLocationId());
        transactionSerial.setSerialId(inventory.getSerialId());
        transactionSerial.setLotId(inventory.getLotId());
        transactionSerial.setQuantity(BigDecimal.ONE);
        transactionSerial.setCompanyId(transaction.getCompanyId());
        transactionSerial.setState(state);
        return transactionSerial;
    }

    private InvTransactionSerial createTransactionSerial(InvTransaction transaction, Serial serial) {
        InvTransactionSerial transactionSerial = new InvTransactionSerial();
        transactionSerial.setId(SnowflakeId.getInstance().nextId());
        transactionSerial.setItemId(transaction.getItemId());
        transactionSerial.setTransactionId(transaction.getId());
        transactionSerial.setHeaderId(transaction.getInvHeaderId());
        transactionSerial.setSerialId(serial.getId());
        transactionSerial.setQuantity(BigDecimal.ONE);
        transactionSerial.setSiteId(transaction.getSiteId());
        transactionSerial.setWarehouseId(transaction.getWarehouseId());
        transactionSerial.setLocationId(transaction.getLocationId());
        transactionSerial.setLotId(transaction.getLotId());
        transactionSerial.setCompanyId(serial.getCompanyId());
        transactionSerial.setState(SerialState.DRAFT.getValue());
        return transactionSerial;
    }

    private SerialInventory createSerialInventory(
            RequestContext context,
            InvTransaction transaction,
            Serial serial
    ) {
        SerialInventory inventory = new SerialInventory();
        inventory.setId(SnowflakeId.getInstance().nextId());
        inventory.setCompanyId(context.getCompanyId());
        inventory.setSerialId(serial.getId());
        inventory.setItemId(serial.getItemId());
        inventory.setSiteId(transaction.getSiteId());
        inventory.setWarehouseId(transaction.getWarehouseId());
        inventory.setLocationId(transaction.getLocationId());
        inventory.setLotId(transaction.getLotId());
        inventory.setQuantity(BigDecimal.ONE);
        inventory.setState(SerialInventoryState.AVAILABLE.getValue());

        return inventory;
    }

    private int getSerialQuantity(BigDecimal quantity) {

        if (quantity == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_required_quantity);
        }

        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ValidationCode.serial_validate_invalid_quantity_positive);
        }

        if (quantity.stripTrailingZeros().scale() > 0) {
            throw new BusinessException(
                    ValidationCode.serial_validate_invalid_quantity_integer);
        }

        return quantity.intValueExact();
    }

    private List<InvTransaction> getTransactions(Long cid, Long headerId) {
        List<InvTransaction> transactions = transactionRepository
                .findByCompanyIdAndInvHeaderId(cid, headerId).toList();

        if (transactions.isEmpty()) {
            log.warn("Transaction not found for header id {}", headerId);
        }

        return transactions;
    }

    private Item requireItem(InvTransaction transaction, Map<Long, Item> itemById) {
        Long transactionId = transaction.getId();
        if (transaction.getItemId() == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_required_item_id,
                    transactionId);
        }
        Item item = itemById.get(transaction.getItemId());
        if (item == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_not_found_item,
                    transactionId);
        }
        return item;
    }

    private Map<Long, Long> getMapCountSerialByTransactionId(
            RequestContext context,
            Set<Long> transactionIds
    ) {
        List<Object[]> countGroupByTransactionId = serialRepository
                .countGroupByTransactionId(context.getCompanyId(), transactionIds);

        return countGroupByTransactionId.stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Long) row[1]
                ));
    }

    private void processAddSerialByNewTransactions(RequestContext context,
                                                   Long headerId,
                                                   List<InvTransaction> transactions,
                                                   List<Serial> wmsSerials,
                                                   List<InvTransactionSerial> wmsTransactionSerials,
                                                   Set<Long> addIds) {
        Map<Long, InvTransaction> transactionMap = transactions.stream()
                .collect(Collectors.toMap(
                        InvTransaction::getId,
                        Function.identity()
                ));

        List<InvTransaction> addTransactions = addIds.stream()
                .map(transactionMap::get)
                .toList();

        createSerialsAndTransactions(context, headerId, addTransactions, wmsSerials, wmsTransactionSerials);
    }

    private void processDeleteSerialByTransaction(RequestContext context, Set<Long> deleteIds) {
        // Xoa serial
        serialRepository.deleteByCompanyIdAndTransactionIdIn(
                context.getCompanyId(), deleteIds);
        // Xoa lich su giao dich serial
        transactionSerialRepository.deleteByCompanyIdAndTransactionIdIn(
                context.getCompanyId(), deleteIds);
    }

    private void processUpdateSerialTransaction(
            RequestContext context,
            Long headerId,
            List<Serial> wmsSerials,
            List<InvTransactionSerial> wmsTransactionSerials,
            Set<Long> existingIds) {

        if (existingIds.isEmpty()) {
            return;
        }

        List<InvTransaction> updateTransactions = invTransactionRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), existingIds);

        Map<Long, Long> countSerialGroup = getMapCountSerialByTransactionId(context, existingIds);

        Map<Long, List<InvTransactionSerial>> serialByTransactionId =
                transactionSerialRepository.findByCompanyIdAndTransactionIdIn(
                                context.getCompanyId(), existingIds)
                .stream()
                .collect(Collectors.groupingBy(InvTransactionSerial::getTransactionId));

        List<InvTransaction> serialTransactionsToCreate = new ArrayList<>();
        List<InvTransaction> serialTransactionsToRecreate = new ArrayList<>();
        Set<Long> transactionIdsToRecreate = new HashSet<>();
        List<InvTransactionSerial> serialHistoriesToDelete = new ArrayList<>();
        Set<Long> serialIdsToDelete = new HashSet<>();

        for (InvTransaction transaction : updateTransactions) {

            // Kiem tra thay doi hang hoa
            List<InvTransactionSerial> serials = serialByTransactionId.getOrDefault(
                    transaction.getId(),
                    Collections.emptyList());

            // Hang hoa thay doi thi tao lai toan bo serial
            if (!serials.isEmpty()) {

                Long itemId = serials.getFirst().getItemId();

                if (!Objects.equals(itemId, transaction.getItemId())) {
                    transactionIdsToRecreate.add(transaction.getId());
                    serialTransactionsToRecreate.add(transaction);
                    continue;
                }
            }

            int transactionQuantity = getSerialQuantity(transaction.getQuantity());
            long serialQuantity = countSerialGroup.getOrDefault(transaction.getId(), 0L);

            // Tang so luong thi sinh them serial
            if (transactionQuantity > serialQuantity) {

                BigDecimal diff = BigDecimal.valueOf(transactionQuantity - serialQuantity);

                InvTransaction serialTransaction = new InvTransaction();
                BeanUtils.copyProperties(transaction, serialTransaction);
                serialTransaction.setQuantity(diff);

                serialTransactionsToCreate.add(serialTransaction);
            }

            // Giam so luong thi xoa bot serial cuoi
            if (transactionQuantity < serialQuantity) {

                int diff = (int) (serialQuantity - transactionQuantity);

                List<InvTransactionSerial> serialsToDelete = serials
                        .stream()
                        .sorted(Comparator.comparing(InvTransactionSerial::getId).reversed())
                        .limit(diff)
                        .toList();

                serialHistoriesToDelete.addAll(serialsToDelete);
                serialsToDelete.stream()
                        .map(InvTransactionSerial::getSerialId)
                        .filter(Objects::nonNull)
                        .forEach(serialIdsToDelete::add);
            }
        }

        if (!transactionIdsToRecreate.isEmpty()) {
            processDeleteSerialByTransaction(context, transactionIdsToRecreate);
        }
        if (!serialHistoriesToDelete.isEmpty()) {
            Set<Long> historyIds = serialHistoriesToDelete.stream()
                    .map(InvTransactionSerial::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            transactionSerialRepository.deleteByCompanyIdAndIdIn(
                    context.getCompanyId(), historyIds);
        }
        if (!serialIdsToDelete.isEmpty()) {
            serialRepository.deleteByCompanyIdAndIdIn(
                    context.getCompanyId(), serialIdsToDelete);
        }
        serialTransactionsToCreate.addAll(serialTransactionsToRecreate);

        createSerialsAndTransactions(context, headerId, serialTransactionsToCreate, wmsSerials, wmsTransactionSerials);
    }

    private void calculateTransactionDiff(RequestContext context,
                                          Long headerId,
                                          List<InvTransaction> transactions,
                                          Set<Long> addIds,
                                          Set<Long> deleteIds,
                                          Set<Long> existingIds) {

        Set<Long> transactionIds = transactions.stream()
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());

        Set<Long> oldTransactionIds = new HashSet<>(
                transactionSerialRepository.findByCompanyIdAndHeaderId(
                        context.getCompanyId(),
                        headerId
                )
        );

        addIds.addAll(transactionIds);
        addIds.removeAll(oldTransactionIds);

        deleteIds.addAll(oldTransactionIds);
        deleteIds.removeAll(transactionIds);

        existingIds.addAll(transactionIds);
        existingIds.retainAll(oldTransactionIds);
    }

    private void createSerialsAndTransactions(RequestContext context,
                                              Long headerId,
                                              List<InvTransaction> transactions,
                                              List<Serial> wmsSerials,
                                              List<InvTransactionSerial> wmsTransactionSerials) {

        log.info("process createSerialsAndTransactions for headerId {}", headerId);
        if (transactions.isEmpty()) {
            return;
        }
        Map<Long, Item> itemById = loadItems(context.getCompanyId(), transactions);
        for (InvTransaction transaction : transactions) {

            Item item = requireItem(transaction, itemById);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            int quantity = getSerialQuantity(transaction.getQuantity());

            // Tao serial cho tung hang hoa
            for (int i = 0; i < quantity; i++) {

                // Tao serial. Dong nhap chua co ma that chi la vi tri giu so luong.
                // Khong luu ma tam dung chung vi se vi pham dinh danh serial trong company.
                Serial serial = Serial.of(
                        context, transaction, item, null, null, SerialState.DRAFT.getValue());
                wmsSerials.add(serial);

                // Tao lich su giao dich serial
                InvTransactionSerial transactionSerial = createTransactionSerial(transaction, serial);
                wmsTransactionSerials.add(transactionSerial);
            }
        }
    }

    private void createTransferTransactionSerialByState(RequestContext context,
                                                        Long headerId,
                                                        String state) {
        List<LotTransaction> lotTransactions = lotTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId).toList();

        Map<Long, InvTransaction> transactionById = getTransactions(context.getCompanyId(), headerId)
                .stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        Map<Long, Item> itemById = loadItems(context.getCompanyId(), new ArrayList<>(transactionById.values()));

        lotTransactions.forEach(lotTransaction -> {
            if (lotTransaction.getRefCode() == null || lotTransaction.getRefCode().isBlank()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transfer_required_ref_code);
            }
        });
        Map<String, List<LotTransaction>> lotTransactionsMap = lotTransactions.stream().collect(Collectors.groupingBy(LotTransaction::getRefCode));

        List<TransferLotPair> serialPairs = new ArrayList<>();

        for (Map.Entry<String, List<LotTransaction>> entry : lotTransactionsMap.entrySet()) {

            String refCode = entry.getKey();
            List<LotTransaction> transactions = entry.getValue();

            LotTransaction source = transactions.stream()
                    .filter(transaction -> RefTypeLot.SOURCE.key().equals(transaction.getRefType()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ValidationCode.serial_validate_transfer_required_source,
                            refCode));

            LotTransaction target = transactions.stream()
                    .filter(transaction -> RefTypeLot.TARGET.key().equals(transaction.getRefType()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ValidationCode.serial_validate_transfer_required_target,
                            refCode));

            long sourceCount = transactions.stream()
                    .filter(row -> RefTypeLot.SOURCE.key().equals(row.getRefType())).count();
            long targetCount = transactions.stream()
                    .filter(row -> RefTypeLot.TARGET.key().equals(row.getRefType())).count();
            if (sourceCount != 1 || targetCount != 1) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transfer_invalid_pair,
                        refCode);
            }
            if (!Objects.equals(source.getInvTransactionId(), target.getInvTransactionId())) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transfer_transaction_mismatch,
                        refCode);
            }
            InvTransaction invTransaction = transactionById.get(source.getInvTransactionId());
            if (invTransaction == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transfer_not_found_transaction,
                        refCode);
            }
            Item item = itemById.get(invTransaction.getItemId());
            if (item == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_item,
                        invTransaction.getId());
            }
            if (!Objects.equals(invTransaction.getItemId(), source.getItemId())
                    || !Objects.equals(invTransaction.getItemId(), target.getItemId())) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transfer_item_mismatch,
                        refCode);
            }
            if (!Boolean.TRUE.equals(item.getSerialRequired())) {
                continue;
            }
            if (source.getQuantity() == null || target.getQuantity() == null
                    || source.getQuantity().compareTo(target.getQuantity()) != 0) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transfer_quantity_mismatch,
                        refCode);
            }
            serialPairs.add(new TransferLotPair(source, target));
        }

        Map<Long, List<SerialInventory>> inventoriesBySourceLot = allocateAvailableInventories(
                context,
                serialPairs.stream().map(TransferLotPair::source).toList());
        List<InvTransactionSerial> transferTransactionSerials = new ArrayList<>();
        List<InventoryMove> inventoryMoves = new ArrayList<>();
        for (TransferLotPair pair : serialPairs) {
            LotTransaction source = pair.source();
            LotTransaction target = pair.target();
            List<SerialInventory> sourceInventories = inventoriesBySourceLot.getOrDefault(
                    source.getId(), List.of());

            // Tao lich su giao dich serial tu ton nguon
            for (SerialInventory sourceInventory : sourceInventories) {
                InvTransactionSerial transferTransactionSerial = createTransferTransactionSerial(sourceInventory,
                        source, target, headerId, state);

                transferTransactionSerials.add(transferTransactionSerial);
            }

            if (SerialState.ACTIVE.getValue().equals(state)) {
                for (SerialInventory inventory : sourceInventories) {
                    inventoryMoves.add(new InventoryMove(
                            inventory.getId(),
                            inventory.getSerialId(),
                            inventory.getItemId(),
                            normalizeLotId(inventory.getLotId()),
                            inventory.getSiteId(),
                            inventory.getWarehouseId(),
                            inventory.getLocationId(),
                            normalizeLotId(target.getLotId()),
                            target.getSiteId(),
                            target.getWarehouseId(),
                            target.getLocationId()));
                }
            }
        }

        if (!inventoryMoves.isEmpty()) {
            int updated = serialInventoryCustomRepository.moveAvailableInventories(
                    context, inventoryMoves);
            if (updated != inventoryMoves.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_inventory_position_changed,
                        inventoryMoves.getFirst().serialId());
            }
        }

        Map<Long, Long> serialCountByTransaction = transferTransactionSerials.stream()
                .collect(Collectors.groupingBy(InvTransactionSerial::getTransactionId, Collectors.counting()));
        transactionById.values().forEach(transaction -> {
            Item item = itemById.get(transaction.getItemId());
            if (item != null && Boolean.TRUE.equals(item.getSerialRequired())) {
                int expected = getSerialQuantity(transaction.getQuantity());
                long actual = serialCountByTransaction.getOrDefault(transaction.getId(), 0L);
                if (actual != expected) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_not_enough_inventory,
                            expected, actual);
                }
            }
        });

        if (!transferTransactionSerials.isEmpty()) {
            insertTransactionSerials(context, transferTransactionSerials, state);
        }
    }

    private void insertTransactionSerials(
            RequestContext context,
            List<InvTransactionSerial> histories,
            String state
    ) {
        try {
            serialInventoryCustomRepository.insertTransactionSerials(context, histories);
        } catch (DataIntegrityViolationException exception) {
            if (SerialState.DRAFT.getValue().equals(state)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_reservation_conflict);
            }
            throw exception;
        }
    }

    private Long normalizeLotId(Long lotId) {
        return lotId == null || lotId == 0L ? null : lotId;
    }

    private SerialInventory createRestoredSerialInventory(
            RequestContext context,
            InvTransactionSerial sourceSerial
    ) {
        return SerialInventory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .serialId(sourceSerial.getSerialId())
                .itemId(sourceSerial.getItemId())
                .lotId(sourceSerial.getLotId())
                .siteId(sourceSerial.getSiteId())
                .warehouseId(sourceSerial.getWarehouseId())
                .locationId(sourceSerial.getLocationId())
                .state(SerialInventoryState.AVAILABLE.getValue())
                .quantity(BigDecimal.ONE)
                .build();
    }

    private void validateCancellationSerialHistory(
            List<InvTransaction> sourceTransactions,
            Map<Long, Item> items,
            List<InvTransactionSerial> sourceSerials
    ) {
        Map<Long, Long> actualByTransaction = sourceSerials.stream()
                .filter(serial -> serial.getTransactionId() != null)
                .collect(Collectors.groupingBy(
                        InvTransactionSerial::getTransactionId,
                        Collectors.counting()));

        Set<Long> sourceTransactionIds = new HashSet<>();
        for (InvTransaction transaction : sourceTransactions) {
            sourceTransactionIds.add(transaction.getId());
            Item item = items.get(transaction.getItemId());
            if (transaction.getItemId() == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_required_item_id,
                        transaction.getId());
            }
            if (item == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_item,
                        transaction.getId());
            }
            int expected = Boolean.TRUE.equals(item.getSerialRequired())
                    ? getSerialQuantity(transaction.getQuantity()) : 0;
            long actual = actualByTransaction.getOrDefault(transaction.getId(), 0L);
            if (actual != expected) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_history_mismatch,
                        transaction.getId(), expected, actual);
            }
        }

        Optional<Long> unknownTransactionId = actualByTransaction.keySet().stream()
                .filter(transactionId -> !sourceTransactionIds.contains(transactionId))
                .findFirst();
        if (unknownTransactionId.isPresent()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_cancel_history_mismatch,
                    unknownTransactionId.get(), 0,
                    actualByTransaction.get(unknownTransactionId.get()));
        }
    }

    private InvTransactionSerial createCancelTransactionSerial(
            InvTransactionSerial source,
            Long cancelHeaderId,
            Long cancelTransactionId
    ) {
        InvTransactionSerial reverse = new InvTransactionSerial();
        reverse.setId(SnowflakeId.getInstance().nextId());
        reverse.setCompanyId(source.getCompanyId());
        reverse.setHeaderId(cancelHeaderId);
        reverse.setTransactionId(cancelTransactionId);
        reverse.setItemId(source.getItemId());
        reverse.setSerialId(source.getSerialId());
        reverse.setQuantity(BigDecimal.ONE);
        reverse.setState(SerialState.CANCELLED.getValue());
        reverse.setSiteId(source.getSiteId());
        reverse.setWarehouseId(source.getWarehouseId());
        reverse.setLocationId(source.getLocationId());
        reverse.setLotId(source.getLotId());
        return reverse;
    }

    private void validateSerialPosition(
            SerialInventory inventory,
            InvTransactionSerial source
    ) {
        if (!Objects.equals(inventory.getItemId(), source.getItemId())
                || !SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                || inventory.getQuantity() == null
                || inventory.getQuantity().compareTo(BigDecimal.ONE) != 0
                || !Objects.equals(inventory.getSiteId(), source.getSiteId())
                || !Objects.equals(inventory.getWarehouseId(), source.getWarehouseId())
                || !Objects.equals(inventory.getLocationId(), source.getLocationId())
                || !Objects.equals(
                        normalizeLotId(inventory.getLotId()), normalizeLotId(source.getLotId()))) {
            throw new BusinessException(
                    ValidationCode.serial_validate_inventory_position_changed,
                    source.getSerialId());
        }
    }

}
*/
