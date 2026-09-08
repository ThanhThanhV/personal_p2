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
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
    private final SequenceService sequenceService;
    private static final String serialPrefix = "serial_";
    private final ItemRepo itemRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final InvHeaderRepo invHeaderRepo;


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
            serialRepository.saveAll(wmsSerials);
        }

        // Luu lich su serial
        if (!wmsTransactionSerials.isEmpty()) {
            transactionSerialRepository.saveAll(wmsTransactionSerials);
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
            serialRepository.saveAll(wmsSerials);
        }

        // Luu lich su serial
        if (!wmsTransactionSerials.isEmpty()) {
            transactionSerialRepository.saveAll(wmsTransactionSerials);
        }

    }

    @Transactional
    public void confirmReceiptSerialApproved(RequestContext context, Long headerId) {
        log.info("process create serial receipt approved");
        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<Serial> wmsSerials = new ArrayList<>();
        List<InvTransactionSerial> wmsTransactionSerials = new ArrayList<>();
        List<SerialInventory> wmsSerialInventorys = new ArrayList<>();

        for (InvTransaction transaction : transactions) {

            Item item = getItem(context.getCompanyId(), transaction);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            List<Serial> serialsDraft = serialRepository.findByCompanyIdAndSourceTransactionIdAndState(
                    context.getCompanyId(),
                    transaction.getId(),
                    "DRAFT");

            if (serialsDraft.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_transaction,
                        transaction.getId());
            }

            List<InvTransactionSerial> wmsTransactionSerialsDraft = transactionSerialRepository
                    .findByCompanyIdAndTransactionIdAndState(context.getCompanyId(),
                            transaction.getId(),
                            "DRAFT");

            if (wmsTransactionSerialsDraft.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_transaction_history,
                        transaction.getId());
            }

            // Cap nhat serial va tao ton serial
            for (Serial serial : serialsDraft) {
                if (item.getSystemSerial()) {
                    String serialCode = createSerialCode(context.getCompanyId(), item);
                    serial.setSerialCode(serialCode);
                }
                serial.setState("ACTIVE");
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
                transactionSerial.setState("ACTIVE");
                wmsTransactionSerials.add(transactionSerial);
            }
        }

        // Luu serial
        if (!wmsSerials.isEmpty()) {
            serialRepository.saveAll(wmsSerials);
        }
        // Luu lich su serial
        if (!wmsTransactionSerials.isEmpty()) {
            transactionSerialRepository.saveAll(wmsTransactionSerials);
        }
        // Luu ton serial
        if (!wmsSerialInventorys.isEmpty()) {
            serialInventoryRepository.saveAll(wmsSerialInventorys);
        }
    }

    @Transactional
    public void createIssueSerialDraft(RequestContext context, Long headerId) {
        log.info("process create serial issue draft");

        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<InvTransactionSerial> issueTransactionSerials = new ArrayList<>();

        for (InvTransaction transaction : transactions) {

            Item item = getItem(context.getCompanyId(), transaction);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            List<SerialInventory> selectedInventories = getAvailableInventories(context, transaction);

            for (SerialInventory inventory : selectedInventories) {
                issueTransactionSerials.add(createIssueTransactionSerial(inventory, transaction, "DRAFT"));
            }
        }

        transactionSerialRepository.saveAll(issueTransactionSerials);
    }

    @Transactional
    public void updateIssueSerialDraft(RequestContext context, Long headerId) {
        // Xoa lich su serial nhap cu
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(context.getCompanyId(), headerId, "DRAFT");
        // Tao lich su serial nhap moi
        createIssueSerialDraft(context, headerId);
    }

    @Transactional
    public void createIssueSerialApproved(RequestContext context, Long headerId) {
        log.info("process create serial issue approved");

        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<InvTransactionSerial> issueTransactionSerialsToSave = new ArrayList<>();
        List<SerialInventory> inventoriesToDel = new ArrayList<>();

        for (InvTransaction transaction : transactions) {

            Item item = getItem(context.getCompanyId(), transaction);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            // Xoa lich su serial nhap cu
            transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(context.getCompanyId(), headerId, "DRAFT");

            List<SerialInventory> selectedInventories = getAvailableInventories(context, transaction);

            for (SerialInventory inventory : selectedInventories) {
                issueTransactionSerialsToSave.add(createIssueTransactionSerial(inventory, transaction, "ACTIVE"));
            }

            // Xoa ton serial
            inventoriesToDel.addAll(selectedInventories);
        }

        transactionSerialRepository.saveAll(issueTransactionSerialsToSave);
        serialInventoryRepository.deleteAllInBatch(inventoriesToDel);
    }

    @Transactional
    public void createTransferSerialDraft(RequestContext context, Long headerId) {
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, "DRAFT");
        createTransferTransactionSerialByState(context, headerId, "DRAFT");
    }

    @Transactional
    public void createTransferSerialApproved(RequestContext context, Long headerId) {
        if (!transactionSerialRepository.findByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, "ACTIVE").isEmpty()) {
            log.info("Skip duplicate transfer serial approval for headerId {}", headerId);
            return;
        }
        // Xoa lich su serial nhap cu
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(context.getCompanyId(), headerId, "DRAFT");
        createTransferTransactionSerialByState(context, headerId, "ACTIVE");
    }

    @Transactional
    public void updateTransferSerialDraft(RequestContext context, Long headerId) {
        createTransferSerialDraft(context, headerId);
    }

    @Transactional
    public void cancelTransferSerialDraft(RequestContext context, Long headerId) {
        cancelSerialDraft(context, headerId, "TRANSFER");
    }

    @Transactional
    public void cancelSerialDraft(RequestContext context, Long headerId, String transactionType) {
        List<InvTransactionSerial> drafts = transactionSerialRepository
                .findByCompanyIdAndHeaderIdAndState(context.getCompanyId(), headerId, "DRAFT");
        if (drafts.isEmpty()) {
            return;
        }
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(
                context.getCompanyId(), headerId, "DRAFT");
        if ("GR".equalsIgnoreCase(transactionType)) {
            List<Long> serialIds = drafts.stream()
                    .map(InvTransactionSerial::getSerialId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            if (!serialIds.isEmpty()) {
                serialRepository.deleteAllByIdInBatch(serialIds);
            }
        }
    }

    @Transactional
    public void reverseDocumentCancelSerials(
            RequestContext context,
            List<InvHeaderDTO> cancelHeaders,
            String transactionType
    ) {
        for (InvHeaderDTO cancelHeader : cancelHeaders) {
            if (cancelHeader == null || cancelHeader.getId() == null
                    || cancelHeader.getRefCode() == null) {
                continue;
            }
            InvHeader sourceHeader = invHeaderRepo
                    .findByCompanyIdAndCode(context.getCompanyId(), cancelHeader.getRefCode())
                    .orElseThrow(() -> new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_source_header,
                            cancelHeader.getRefCode()));
            List<InvTransactionSerial> sourceSerials = transactionSerialRepository
                    .findByCompanyIdAndHeaderIdAndState(
                            context.getCompanyId(), sourceHeader.getId(), "ACTIVE");
            if (sourceSerials.isEmpty()) {
                continue;
            }
            Map<Long, InvTransaction> cancelTransactionBySourceId = transactionRepository
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), cancelHeader.getId())
                    .filter(transaction -> transaction.getRefId() != null)
                    .collect(Collectors.toMap(InvTransaction::getRefId, Function.identity()));

            List<InvTransactionSerial> reverseHistories = new ArrayList<>();
            List<SerialInventory> inventoriesToSave = new ArrayList<>();
            List<SerialInventory> inventoriesToDelete = new ArrayList<>();
            Set<Long> cancelledReceiptSerialIds = new HashSet<>();

            for (InvTransactionSerial sourceSerial : sourceSerials) {
                InvTransaction cancelTransaction = cancelTransactionBySourceId.get(
                        sourceSerial.getTransactionId());
                if (cancelTransaction == null) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_transaction,
                            sourceSerial.getTransactionId());
                }
                Optional<SerialInventory> currentInventory = serialInventoryRepository
                        .findByCompanyIdAndSerialId(context.getCompanyId(), sourceSerial.getSerialId());

                if ("GR".equalsIgnoreCase(transactionType)) {
                    SerialInventory inventory = currentInventory.orElseThrow(() -> new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_inventory,
                            sourceSerial.getSerialId(), transactionType));
                    validateSerialPosition(inventory, sourceSerial, false);
                    inventoriesToDelete.add(inventory);
                    cancelledReceiptSerialIds.add(sourceSerial.getSerialId());
                } else if ("GI".equalsIgnoreCase(transactionType)) {
                    if (currentInventory.isPresent()) {
                        throw new BusinessException(
                                ValidationCode.serial_validate_cancel_inventory_exists,
                                sourceSerial.getSerialId());
                    }
                    inventoriesToSave.add(createRestoredSerialInventory(context, sourceSerial));
                } else if ("TRANSFER".equalsIgnoreCase(transactionType)) {
                    SerialInventory inventory = currentInventory.orElseThrow(() -> new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_inventory,
                            sourceSerial.getSerialId(), transactionType));
                    validateSerialPosition(inventory, sourceSerial, true);
                    inventory.setSiteId(sourceSerial.getSiteId());
                    inventory.setWarehouseId(sourceSerial.getWarehouseId());
                    inventory.setLocationId(sourceSerial.getLocationId());
                    inventory.setLotId(sourceSerial.getLotId());
                    inventoriesToSave.add(inventory);
                } else {
                    continue;
                }
                reverseHistories.add(createCancelTransactionSerial(
                        sourceSerial, cancelHeader.getId(), cancelTransaction.getId(), transactionType));
            }

            if (!inventoriesToDelete.isEmpty()) {
                serialInventoryRepository.deleteAllInBatch(inventoriesToDelete);
            }
            if (!inventoriesToSave.isEmpty()) {
                serialInventoryRepository.saveAll(inventoriesToSave);
            }
            if (!cancelledReceiptSerialIds.isEmpty()) {
                List<Serial> serials = serialRepository.findAllById(cancelledReceiptSerialIds);
                List<Serial> companySerials = serials.stream()
                        .filter(serial -> Objects.equals(serial.getCompanyId(), context.getCompanyId()))
                        .toList();
                if (companySerials.size() != cancelledReceiptSerialIds.size()) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_master);
                }
                companySerials.forEach(serial -> serial.setState("CANCELLED"));
                serialRepository.saveAll(companySerials);
            }
            if (!reverseHistories.isEmpty()) {
                transactionSerialRepository.saveAll(reverseHistories);
            }
        }
    }

    @Transactional
    public ImportResult importData(RequestContext context, ImportSerials importSerials) {

        Long companyId = context.getCompanyId();
        Long headerId = importSerials.getHeaderId();

        validateReceiptHeader(companyId, headerId);

        List<SerialDTO> imports = importSerials.getSerials();

        if (imports == null || imports.isEmpty()) {
            return ImportResult.success(0);
        }

        List<InvTransaction> transactions = getTransactions(companyId, headerId);

        Map<Long, Item> itemById = loadItems(companyId, transactions);
        Map<String, Item> itemByCode = mapItemByCode(itemById);
        Map<Long, Long> itemIdByTransactionId = mapTransactionItem(transactions);

        Map<Long, List<InvTransactionSerial>> serialsByItem = loadDraftSerials(companyId, headerId, itemIdByTransactionId);

        Map<Long, Serial> serialById = loadSerials(companyId, headerId);

        validateImport(imports, itemByCode, serialsByItem);

        checkExistingSerials(companyId, headerId, imports);

        validateSerialQuantity(imports, itemByCode, itemById, serialsByItem);

        try {
            updateSerials(imports, itemByCode, serialsByItem, serialById);
            // Day du lieu xuong database tai day de loi trung khi chay dong thoi
            // duoc tra ve theo ma validation serial thay vi lo loi rang buoc database.
            serialRepository.flush();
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

        if (!"GR".equals(header.getTransaction())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_invalid_header_type,
                    header.getTransaction());
        }
    }

    private Map<Long, Item> loadItems(Long companyId, List<InvTransaction> transactions) {
        Set<Long> itemIds = transactions.stream()
                .map(InvTransaction::getItemId)
                .collect(Collectors.toSet());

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
                                "DRAFT"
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

            long required = entry.getValue().size();
            long imported = importCountByItem.getOrDefault(itemId, 0L);

            if (imported < required) {
                Item item = itemById.get(itemId);

                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_enough_quantity,
                        required - imported,
                        item.getCode(),
                        required,
                        imported);
            }
        }
    }

    private void updateSerials(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, List<InvTransactionSerial>> serialsByItem,
            Map<Long, Serial> serialById
    ) {
        Map<Long, Integer> indexByItem = new HashMap<>();

        for (SerialDTO dto : imports) {

            String itemCode = dto.getItemCode().trim();
            String serialCode = dto.getSerialCode().trim();

            Item item = itemByCode.get(itemCode);

            List<InvTransactionSerial> draftSerials = serialsByItem.get(item.getId());

            int index = indexByItem.getOrDefault(item.getId(), 0);

            // Da du so luong thi bo qua serial du
            if (index >= draftSerials.size()) {
                continue;
            }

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

            indexByItem.put(item.getId(), index + 1);
        }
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

        Set<String> existingSerialCodes =
                serialRepository.findExistingSerialCodes(
                        companyId,
                        headerId,
                        importedSerialCodes.toArray(String[]::new)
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

    private List<SerialInventory> getAvailableInventoriesDetail(RequestContext context,
                                                                   int quantity,
                                                                   Long itemId,
                                                                   Long lotId,
                                                                   Long siteId,
                                                                   Long warehouseId,
                                                                   Long locationId,
                                                                   Set<Long> excludedSerialIds) {
        List<SerialInventory> availableInventories = serialInventoryRepository
                .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndLocationIdAndStateOrderByIdAsc(
                        context.getCompanyId(),
                        itemId,
                        normalizeLotId(lotId),
                        siteId,
                        warehouseId,
                        locationId,
                        "AVAILABLE");
        Set<Long> unavailableSerialIds = new HashSet<>(excludedSerialIds);
        unavailableSerialIds.addAll(transactionSerialRepository.findSerialIdsByCompanyIdAndState(
                context.getCompanyId(), "DRAFT"));
        List<SerialInventory> result = availableInventories
                .stream()
                .filter(inventory -> !unavailableSerialIds.contains(inventory.getSerialId()))
                .limit(quantity)
                .toList();

        if (result.size() < quantity) {
            throw new BusinessException(
                    ValidationCode.serial_validate_not_enough_inventory,
                    quantity, result.size());
        }

        return result;
    }

    private List<SerialInventory> getAvailableInventories(
            RequestContext context,
            InvTransaction transaction) {

        List<LotTransaction> lotTransactions = lotTransactionRepo.findAllByCompanyIdAndInvTransactionIdIn(
                context.getCompanyId(),
                Set.of(transaction.getId()));

        if (lotTransactions.isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_not_found_lot_transaction,
                    transaction.getId());
        }

        int quantity = getSerialQuantity(transaction.getQuantity());

        List<SerialInventory> selectedInventories = new ArrayList<>();
        Set<Long> selectedSerialIds = new HashSet<>();

        for (LotTransaction lotTransaction : lotTransactions) {

            List<SerialInventory> inventoriesByLot = getAvailableInventoriesDetail(
                    context,
                    lotTransaction.getQuantity().intValueExact(),
                    transaction.getItemId(),
                    lotTransaction.getLotId(),
                    lotTransaction.getSiteId(),
                    lotTransaction.getWarehouseId(),
                    lotTransaction.getLocationId(),
                    selectedSerialIds);

            selectedInventories.addAll(inventoriesByLot);
            inventoriesByLot.stream().map(SerialInventory::getSerialId).forEach(selectedSerialIds::add);
        }

        if (selectedInventories.size() < quantity) {
            throw new BusinessException(
                    ValidationCode.serial_validate_not_enough_inventory,
                    quantity, selectedInventories.size());
        }

        return selectedInventories;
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
        transactionSerial.setState("DRAFT");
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
        inventory.setState("AVAILABLE");

        return inventory;
    }

    private String createSerialCode(Long cid, Item item) {
        return Boolean.TRUE.equals(item.getSerialRequired())
                ? sequenceService.nextSerialCode(cid, serialPrefix)
                : "";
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

    private Item getItem(Long cid, InvTransaction transaction) {

        Long transactionId = transaction.getId();

        if (transaction.getItemId() == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_required_item_id,
                    transactionId);
        }

        return itemRepo.findByCompanyIdAndId(cid, transaction.getItemId())
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_not_found_item,
                        transactionId));
    }

    private Map<Long, Long> getMapCountSerialByTransactionId(RequestContext context, List<Long> transactionIds) {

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
        List<Long> ids = deleteIds.stream().toList();
        // Xoa serial
        serialRepository.deleteByCompanyIdAndTransactionIdIn(context.getCompanyId(), ids);
        // Xoa lich su giao dich serial
        transactionSerialRepository.deleteByCompanyIdAndTransactionIdIn(context.getCompanyId(), ids);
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

        List<InvTransaction> updateTransactions = invTransactionRepo.findAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                existingIds);

        Map<Long, Long> countSerialGroup = getMapCountSerialByTransactionId(context, new ArrayList<>(existingIds));

        Map<Long, List<InvTransactionSerial>> serialByTransactionId = transactionSerialRepository
                .findByCompanyIdAndTransactionIdIn(context.getCompanyId(), new ArrayList<>(existingIds))
                .stream()
                .collect(Collectors.groupingBy(InvTransactionSerial::getTransactionId));

        List<InvTransaction> serialTransactionsToCreate = new ArrayList<>();

        for (InvTransaction transaction : updateTransactions) {

            // Kiem tra thay doi hang hoa
            List<InvTransactionSerial> serials = serialByTransactionId.getOrDefault(
                    transaction.getId(),
                    Collections.emptyList());

            // Hang hoa thay doi thi tao lai toan bo serial
            if (!serials.isEmpty()) {

                Long itemId = serials.getFirst().getItemId();

                if (!Objects.equals(itemId, transaction.getItemId())) {
                    processDeleteSerialByTransaction(context, Set.of(transaction.getId()));
                    createSerialsAndTransactions(context, headerId, List.of(transaction),
                            wmsSerials, wmsTransactionSerials);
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

                List<Long> serialIds = serialsToDelete.stream().map(InvTransactionSerial::getSerialId).toList();

                transactionSerialRepository.deleteAllInBatch(serialsToDelete);
                serialRepository.deleteAllByIdInBatch(serialIds);
            }
        }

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
        for (InvTransaction transaction : transactions) {

            Item item = getItem(context.getCompanyId(), transaction);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            int quantity = getSerialQuantity(transaction.getQuantity());

            // Tao serial cho tung hang hoa
            for (int i = 0; i < quantity; i++) {

                // Tao serial. Dong nhap chua co ma that chi la vi tri giu so luong.
                // Khong luu ma tam dung chung vi se vi pham dinh danh serial trong company.
                Serial serial = Serial.of(context, transaction, item, null, null,"DRAFT");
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

        List<InvTransactionSerial> transferTransactionSerials = new ArrayList<>();
        Set<Long> selectedSerialIds = new HashSet<>();

        for (Map.Entry<String, List<LotTransaction>> entry : lotTransactionsMap.entrySet()) {

            String refCode = entry.getKey();
            List<LotTransaction> transactions = entry.getValue();

            LotTransaction source = transactions.stream()
                    .filter(transaction -> "source".equals(transaction.getRefType()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ValidationCode.serial_validate_transfer_required_source,
                            refCode));

            LotTransaction target = transactions.stream()
                    .filter(transaction -> "target".equals(transaction.getRefType()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ValidationCode.serial_validate_transfer_required_target,
                            refCode));

            long sourceCount = transactions.stream().filter(row -> "source".equals(row.getRefType())).count();
            long targetCount = transactions.stream().filter(row -> "target".equals(row.getRefType())).count();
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

            // Lay ton serial nguon
            List<SerialInventory> sourceInventories = getAvailableInventoriesDetail(
                    context,
                    source.getQuantity().intValueExact(),
                    source.getItemId(),
                    source.getLotId(),
                    source.getSiteId(),
                    source.getWarehouseId(),
                    source.getLocationId(),
                    selectedSerialIds);

            // Tao lich su giao dich serial tu ton nguon
            for (SerialInventory sourceInventory : sourceInventories) {
                InvTransactionSerial transferTransactionSerial = createTransferTransactionSerial(sourceInventory,
                        source, target, headerId, state);

                transferTransactionSerials.add(transferTransactionSerial);
                selectedSerialIds.add(sourceInventory.getSerialId());
            }

            if ("ACTIVE".equals(state)) {
                for (SerialInventory inventory : sourceInventories) {
                    inventory.setLotId(normalizeLotId(target.getLotId()));
                    inventory.setSiteId(target.getSiteId());
                    inventory.setWarehouseId(target.getWarehouseId());
                    inventory.setLocationId(target.getLocationId());
                }

                // Luu ton serial tai dich
                serialInventoryRepository.saveAll(sourceInventories);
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
            transactionSerialRepository.saveAll(transferTransactionSerials);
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
                .state("AVAILABLE")
                .quantity(BigDecimal.ONE)
                .build();
    }

    private InvTransactionSerial createCancelTransactionSerial(
            InvTransactionSerial source,
            Long cancelHeaderId,
            Long cancelTransactionId,
            String transactionType
    ) {
        InvTransactionSerial reverse = new InvTransactionSerial();
        reverse.setId(SnowflakeId.getInstance().nextId());
        reverse.setCompanyId(source.getCompanyId());
        reverse.setHeaderId(cancelHeaderId);
        reverse.setTransactionId(cancelTransactionId);
        reverse.setItemId(source.getItemId());
        reverse.setSerialId(source.getSerialId());
        reverse.setQuantity(BigDecimal.ONE);
        reverse.setState("CANCELLED");
        if ("TRANSFER".equalsIgnoreCase(transactionType)) {
            reverse.setSiteId(source.getToSiteId());
            reverse.setWarehouseId(source.getToWarehouseId());
            reverse.setLocationId(source.getToLocationId());
            reverse.setLotId(source.getToLotId());
            reverse.setToSiteId(source.getSiteId());
            reverse.setToWarehouseId(source.getWarehouseId());
            reverse.setToLocationId(source.getLocationId());
            reverse.setToLotId(source.getLotId());
        } else {
            reverse.setSiteId(source.getSiteId());
            reverse.setWarehouseId(source.getWarehouseId());
            reverse.setLocationId(source.getLocationId());
            reverse.setLotId(source.getLotId());
        }
        return reverse;
    }

    private void validateSerialPosition(
            SerialInventory inventory,
            InvTransactionSerial source,
            boolean target
    ) {
        Long siteId = target ? source.getToSiteId() : source.getSiteId();
        Long warehouseId = target ? source.getToWarehouseId() : source.getWarehouseId();
        Long locationId = target ? source.getToLocationId() : source.getLocationId();
        Long lotId = target ? source.getToLotId() : source.getLotId();
        if (!Objects.equals(inventory.getSiteId(), siteId)
                || !Objects.equals(inventory.getWarehouseId(), warehouseId)
                || !Objects.equals(inventory.getLocationId(), locationId)
                || !Objects.equals(inventory.getLotId(), lotId)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_inventory_position_changed,
                    source.getSerialId());
        }
    }

}
