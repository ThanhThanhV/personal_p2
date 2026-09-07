/*
package com.xdp.inv.wms.operation.service;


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
import com.xdp.inv.wms.operation.dto.*;
import com.xdp.inv.wms.operation.model.WmsInvTransactionSerial;
import com.xdp.inv.wms.operation.model.WmsSerial;
import com.xdp.inv.wms.operation.model.WmsSerialInventory;
import com.xdp.inv.wms.operation.repository.WmsInvTransactionSerialRepo;
import com.xdp.inv.wms.operation.repository.WmsSerialInventoryRepo;
import com.xdp.inv.wms.operation.repository.WmsSerialRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsSerialService {

    private final InvTransactionRepo transactionRepository;
    private final WmsSerialRepo serialRepository;
    private final WmsInvTransactionSerialRepo transactionSerialRepository;
    private final WmsSerialInventoryRepo serialInventoryRepository;
    private final SequenceService sequenceService;
    private static final String serialPrefix = "serial_";
    private static final String sequenceDraft = "XXXXXXXX";
    private final ItemRepo itemRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final InvHeaderRepo invHeaderRepo;


    @Transactional(readOnly = true)
    public Page<WmsSerialSummaryResponse> search(RequestContext context, WmsSerialFilter filter, Pageable pageable) {

        return serialRepository.search(
                context.getCompanyId(),
                filter.getKeyword(),
                filter.getState(),
                pageable);
    }

    @Transactional(readOnly = true)
    public Page<WmsSerialByHeaderResponse> searchByHeader(RequestContext context, WmsSerialFilter filter, Pageable pageable) {

        return serialRepository.searchByHeader(
                context.getCompanyId(),
                filter.getKeyword(),
                filter.getTransactionIds(),
                filter.getHeaderId(),
                pageable);
    }

    @Transactional(readOnly = true)
    public WmsSerialDetailsResponse serialDetails(RequestContext context, Long serialId) {
        WmsSerialDetailsResponse response = new WmsSerialDetailsResponse();
        WmsSerialInventory inventory = serialInventoryRepository
                .findByCompanyIdAndSerialId(context.getCompanyId(), serialId).orElse(new WmsSerialInventory());
        response.setInventory(inventory);
        List<WmsInvTransactionSerialResponse> transactionSerials = transactionSerialRepository
                .getTransactionBySerialId(context.getCompanyId(), serialId);
        response.setTransactionSerials(transactionSerials);
        return response;
    }

    @Transactional
    public void createReceiptSerialDraft(RequestContext context, Long headerId) {
        log.info("process create serial receipt draft");
        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<WmsSerial> wmsSerials = new ArrayList<>();
        List<WmsInvTransactionSerial> wmsTransactionSerials = new ArrayList<>();

        // create serial each transaction
        createSerialsAndTransactions(context, headerId, transactions, wmsSerials, wmsTransactionSerials);

        // save serial
        if (!wmsSerials.isEmpty()) {
            serialRepository.saveAll(wmsSerials);
        }

        // save serial - history
        if (!wmsTransactionSerials.isEmpty()) {
            transactionSerialRepository.saveAll(wmsTransactionSerials);
        }
    }

    @Transactional
    public void updateReceiptSerialDraft(RequestContext context, Long headerId) {
        log.info("process update serial receipt draft");

        List<WmsSerial> wmsSerials = new ArrayList<>();
        List<WmsInvTransactionSerial> wmsTransactionSerials = new ArrayList<>();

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

        // save serial
        if (!wmsSerials.isEmpty()) {
            serialRepository.saveAll(wmsSerials);
        }

        // save serial - history
        if (!wmsTransactionSerials.isEmpty()) {
            transactionSerialRepository.saveAll(wmsTransactionSerials);
        }

    }

    @Transactional
    public void confirmReceiptSerialApproved(RequestContext context, Long headerId) {
        log.info("process create serial receipt approved");
        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<WmsSerial> wmsSerials = new ArrayList<>();
        List<WmsInvTransactionSerial> wmsTransactionSerials = new ArrayList<>();
        List<WmsSerialInventory> wmsSerialInventorys = new ArrayList<>();

        for (InvTransaction transaction : transactions) {

            Item item = getItem(context.getCompanyId(), transaction);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            List<WmsSerial> serialsDraft = serialRepository.findByCompanyIdAndSourceTransactionIdAndState(
                    context.getCompanyId(),
                    transaction.getId(),
                    "DRAFT");

            if (serialsDraft.isEmpty()) {
                throw new BusinessException("serial not found for transaction " + transaction.getId());
            }

            List<WmsInvTransactionSerial> wmsTransactionSerialsDraft = transactionSerialRepository
                    .findByCompanyIdAndTransactionIdAndState(context.getCompanyId(),
                            transaction.getId(),
                            "DRAFT");

            if (wmsTransactionSerialsDraft.isEmpty()) {
                throw new BusinessException("transaction - serial not found for transaction " + transaction.getId());
            }

            // update serial and create inventory
            for (WmsSerial serial : serialsDraft) {
                if (item.getSystemSerial()) {
                    String serialCode = createSerialCode(context.getCompanyId(), item);
                    serial.setSerialCode(serialCode);
                }
                serial.setState("ACTIVE");
                wmsSerials.add(serial);

                WmsSerialInventory wmsSerialInventory = createSerialInventory(context, transaction, serial);
                wmsSerialInventorys.add(wmsSerialInventory);
            }

            // update transaction - serial
            for (WmsInvTransactionSerial transactionSerial : wmsTransactionSerialsDraft) {
                transactionSerial.setSiteId(transaction.getSiteId());
                transactionSerial.setWarehouseId(transaction.getWarehouseId());
                transactionSerial.setLocationId(transaction.getLocationId());
                transactionSerial.setLotId(transaction.getLotId());
                transactionSerial.setState("ACTIVE");
                wmsTransactionSerials.add(transactionSerial);
            }
        }

        // save serial
        if (!wmsSerials.isEmpty()) {
            serialRepository.saveAll(wmsSerials);
        }
        // save serial - history
        if (!wmsTransactionSerials.isEmpty()) {
            transactionSerialRepository.saveAll(wmsTransactionSerials);
        }
        // save serial inventory
        if (!wmsSerialInventorys.isEmpty()) {
            serialInventoryRepository.saveAll(wmsSerialInventorys);
        }
    }

    @Transactional
    public void createIssueSerialDraft(RequestContext context, Long headerId) {
        log.info("process create serial issue draft");

        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<WmsInvTransactionSerial> issueTransactionSerials = new ArrayList<>();

        for (InvTransaction transaction : transactions) {

            Item item = getItem(context.getCompanyId(), transaction);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            List<WmsSerialInventory> selectedInventories = getAvailableInventories(context, transaction);

            for (WmsSerialInventory inventory : selectedInventories) {
                issueTransactionSerials.add(createIssueTransactionSerial(inventory, transaction, "DRAFT"));
            }
        }

        transactionSerialRepository.saveAll(issueTransactionSerials);
    }

    @Transactional
    public void updateIssueSerialDraft(RequestContext context, Long headerId) {
        // delete old serial - transaction
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(context.getCompanyId(), headerId, "DRAFT");
        // create new serial - transaction
        createIssueSerialDraft(context, headerId);
    }

    @Transactional
    public void createIssueSerialApproved(RequestContext context, Long headerId) {
        log.info("process create serial issue approved");

        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<WmsInvTransactionSerial> issueTransactionSerialsToSave = new ArrayList<>();
        List<WmsSerialInventory> inventoriesToDel = new ArrayList<>();

        for (InvTransaction transaction : transactions) {

            Item item = getItem(context.getCompanyId(), transaction);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            // delete old serial - transaction
            transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(context.getCompanyId(), headerId, "DRAFT");

            List<WmsSerialInventory> selectedInventories = getAvailableInventories(context, transaction);

            for (WmsSerialInventory inventory : selectedInventories) {
                issueTransactionSerialsToSave.add(createIssueTransactionSerial(inventory, transaction, "ACTIVE"));
            }

            // delete inventory
            inventoriesToDel.addAll(selectedInventories);
        }

        transactionSerialRepository.saveAll(issueTransactionSerialsToSave);
        serialInventoryRepository.deleteAllInBatch(inventoriesToDel);
    }

    @Transactional
    public void createTransferSerialDraft(RequestContext context, Long headerId) {
        createTransferTransactionSerialByState(context, headerId, "DRAFT");
    }

    @Transactional
    public void createTransferSerialApproved(RequestContext context, Long headerId) {
        // delete old serial - transaction
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(context.getCompanyId(), headerId, "DRAFT");
        createTransferTransactionSerialByState(context, headerId, "ACTIVE");
    }

    @Transactional
    public void updateTransferSerialDraft(RequestContext context, Long headerId) {
        // delete old serial - transaction
        transactionSerialRepository.deleteByCompanyIdAndHeaderIdAndState(context.getCompanyId(), headerId, "DRAFT");
        // create new serial - transaction
        createTransferSerialDraft(context, headerId);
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

        Map<Long, List<WmsInvTransactionSerial>> serialsByItem = loadDraftSerials(companyId, headerId, itemIdByTransactionId);

        Map<Long, WmsSerial> serialById = loadSerials(companyId, headerId);

        validateImport(imports, itemByCode, serialsByItem);

        checkExistingSerials(companyId, imports);

        validateSerialQuantity(imports, itemByCode, itemById, serialsByItem);

        updateSerials(imports, itemByCode, serialsByItem, serialById);

        return ImportResult.success(imports.size());
    }

    private void validateReceiptHeader(Long companyId, Long headerId) {

        InvHeader header = invHeaderRepo.findByCompanyIdAndId(companyId, headerId)
                .orElseThrow(() -> new BusinessException("Header not found"));

        if (!"GR".equals(header.getTransaction())) {
            throw new BusinessException("Invalid header type, should be GR");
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

    private Map<Long, List<WmsInvTransactionSerial>> loadDraftSerials(
            Long companyId,
            Long headerId,
            Map<Long, Long> itemIdByTransactionId
    ) {
        List<WmsInvTransactionSerial> transactionSerials =
                transactionSerialRepository
                        .findByCompanyIdAndHeaderIdAndState(
                                companyId,
                                headerId,
                                "DRAFT"
                        );

        if (transactionSerials.isEmpty()) {
            throw new BusinessException("No draft serial found for receipt");
        }

        return transactionSerials.stream()
                .sorted(Comparator.comparing(WmsInvTransactionSerial::getId))
                .collect(Collectors.groupingBy(
                        ts -> {
                            Long itemId = itemIdByTransactionId.get(ts.getTransactionId());

                            if (itemId == null) {
                                throw new BusinessException(
                                        "Transaction not found: " + ts.getTransactionId()
                                );
                            }

                            return itemId;
                        },
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
    }

    private Map<Long, WmsSerial> loadSerials(
            Long companyId,
            Long headerId
    ) {
        return serialRepository.findSerialsByHeaderId(companyId, headerId)
                .stream()
                .collect(Collectors.toMap(
                        WmsSerial::getId,
                        Function.identity()
                ));
    }

    private void validateSerialQuantity(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, Item> itemById,
            Map<Long, List<WmsInvTransactionSerial>> serialsByItem
    ) {
        Map<Long, Long> importCountByItem = imports.stream()
                .collect(Collectors.groupingBy(
                        dto -> itemByCode
                                .get(dto.getItemCode().trim())
                                .getId(),
                        Collectors.counting()
                ));

        for (Map.Entry<Long, List<WmsInvTransactionSerial>> entry
                : serialsByItem.entrySet()) {

            Long itemId = entry.getKey();

            long required = entry.getValue().size();
            long imported = importCountByItem.getOrDefault(itemId, 0L);

            if (imported < required) {
                Item item = itemById.get(itemId);

                throw new BusinessException(String.format(
                        "Missing %d serial(s) for item [%s]. Required: %d, imported: %d",
                        required - imported,
                        item.getCode(),
                        required,
                        imported
                ));
            }
        }
    }

    private void updateSerials(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, List<WmsInvTransactionSerial>> serialsByItem,
            Map<Long, WmsSerial> serialById
    ) {
        Map<Long, Integer> indexByItem = new HashMap<>();

        for (SerialDTO dto : imports) {

            String itemCode = dto.getItemCode().trim();
            String serialCode = dto.getSerialCode().trim();

            Item item = itemByCode.get(itemCode);

            List<WmsInvTransactionSerial> draftSerials = serialsByItem.get(item.getId());

            int index = indexByItem.getOrDefault(item.getId(), 0);

            // Đã đủ quantity → bỏ qua serial dư
            if (index >= draftSerials.size()) {
                continue;
            }

            WmsInvTransactionSerial transactionSerial = draftSerials.get(index);

            WmsSerial serial = serialById.get(transactionSerial.getSerialId());

            if (serial == null) {
                throw new BusinessException("Draft serial not found for item: " + itemCode);
            }

            serial.setSupplierSerialCode(serialCode);

            indexByItem.put(item.getId(), index + 1);
        }
    }

    private void validateImport(
            List<SerialDTO> imports,
            Map<String, Item> itemByCode,
            Map<Long, List<WmsInvTransactionSerial>> serialsByItem
    ) {
        Set<String> importedCodes = new HashSet<>();

        for (SerialDTO dto : imports) {

            String itemCode = trim(dto.getItemCode());
            String serialCode = trim(dto.getSerialCode());

            if (itemCode == null || itemCode.isBlank()) {
                throw new BusinessException("Item code is empty");
            }

            if (serialCode == null || serialCode.isBlank()) {
                throw new BusinessException(
                        "Serial code is empty for item: " + itemCode
                );
            }

            if (!importedCodes.add(serialCode)) {
                throw new BusinessException(
                        "Duplicate serial in import file: " + serialCode
                );
            }

            Item item = itemByCode.get(itemCode);

            if (item == null) {
                throw new BusinessException(
                        "Item does not exist in receipt: " + itemCode
                );
            }

            if (!Boolean.TRUE.equals(item.getSerialRequired())) {
                throw new BusinessException(
                        "Item does not require serial: " + itemCode
                );
            }

            List<WmsInvTransactionSerial> draftSerials =
                    serialsByItem.get(item.getId());

            if (draftSerials == null || draftSerials.isEmpty()) {
                throw new BusinessException(
                        "No draft serial found for item: " + itemCode
                );
            }
        }
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    private void checkExistingSerials(
            Long companyId,
            List<SerialDTO> imports
    ) {
        Set<String> importedSerialCodes = imports.stream()
                .map(SerialDTO::getSerialCode)
                .filter(Objects::nonNull)
                .map(String::trim)
                .collect(Collectors.toSet());

        Set<String> existingSerialCodes =
                serialRepository.findExistingSerialCodesAndState(
                        companyId,
                        importedSerialCodes.toArray(String[]::new),
                        "ACTIVE"
                );

        if (!existingSerialCodes.isEmpty()) {
            throw new BusinessException(
                    "Serial already exists: "
                            + existingSerialCodes.iterator().next()
            );
        }
    }

    private WmsInvTransactionSerial createTransferTransactionSerial(WmsSerialInventory inventory,
                                                                    LotTransaction source,
                                                                    LotTransaction target,
                                                                    Long headerId,
                                                                    String state) {
        WmsInvTransactionSerial transferTransactionSerial = new WmsInvTransactionSerial();
        transferTransactionSerial.setId(SnowflakeId.getInstance().nextId());
        transferTransactionSerial.setState(state);
        transferTransactionSerial.setCompanyId(inventory.getCompanyId());
        transferTransactionSerial.setItemId(inventory.getItemId());
        transferTransactionSerial.setHeaderId(headerId);
        transferTransactionSerial.setQuantity(BigDecimal.ONE);
        transferTransactionSerial.setSerialId(inventory.getSerialId());
        //source
        transferTransactionSerial.setSiteId(source.getSiteId());
        transferTransactionSerial.setWarehouseId(source.getWarehouseId());
        transferTransactionSerial.setLocationId(source.getLocationId());
        transferTransactionSerial.setLotId(source.getLotId());
        // target
        transferTransactionSerial.setToSiteId(target.getSiteId());
        transferTransactionSerial.setToWarehouseId(target.getWarehouseId());
        transferTransactionSerial.setToLocationId(target.getLocationId());
        transferTransactionSerial.setToLotId(target.getLotId());
        return transferTransactionSerial;
    }

    private List<WmsSerialInventory> getAvailableInventoriesDetail(RequestContext context,
                                                                   int quantity,
                                                                   Long itemId,
                                                                   Long lotId,
                                                                   Long siteId,
                                                                   Long warehouseId) {
        Pageable pageable = PageRequest.of(0, quantity,
                Sort.by(Sort.Direction.ASC, "id"));

        List<WmsSerialInventory> result = serialInventoryRepository
                .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndStateOrderByIdAsc(
                        context.getCompanyId(),
                        itemId,
                        lotId,
                        siteId,
                        warehouseId,
                        "AVAILABLE",
                        pageable);

        if (result.size() < quantity) {
            throw new BusinessException("Serial inventory not enough for transaction, expected: "
                    + quantity
                    + ", actual: "
                    + result.size()
            );
        }

        return result;
    }

    private List<WmsSerialInventory> getAvailableInventories(
            RequestContext context,
            InvTransaction transaction) {

        List<LotTransaction> lotTransactions = lotTransactionRepo.findAllByCompanyIdAndInvTransactionIdIn(
                context.getCompanyId(),
                Set.of(transaction.getId()));

        if (lotTransactions.isEmpty()) {
            throw new BusinessException("LotTransaction not found for transaction " + transaction.getId());
        }

        int quantity = getSerialQuantity(transaction.getQuantity());

        List<WmsSerialInventory> selectedInventories = new ArrayList<>();

        for (LotTransaction lotTransaction : lotTransactions) {

            List<WmsSerialInventory> inventoriesByLot = getAvailableInventoriesDetail(
                    context,
                    lotTransaction.getQuantity().intValueExact(),
                    transaction.getItemId(),
                    lotTransaction.getLotId(),
                    transaction.getSiteId(),
                    transaction.getWarehouseId());

            selectedInventories.addAll(inventoriesByLot);
        }

        if (selectedInventories.size() < quantity) {
            throw new BusinessException("Serial inventory not enough for transaction, expected: "
                    + quantity
                    + ", actual: "
                    + selectedInventories.size()
            );
        }

        return selectedInventories;
    }


    private WmsInvTransactionSerial createIssueTransactionSerial(WmsSerialInventory inventory,
                                                                 InvTransaction transaction, String state) {
        WmsInvTransactionSerial transactionSerial = new WmsInvTransactionSerial();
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

    private WmsInvTransactionSerial createTransactionSerial(InvTransaction transaction, WmsSerial serial) {
        WmsInvTransactionSerial transactionSerial = new WmsInvTransactionSerial();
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

    private WmsSerialInventory createSerialInventory(
            RequestContext context,
            InvTransaction transaction,
            WmsSerial serial
    ) {
        WmsSerialInventory inventory = new WmsSerialInventory();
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

    private String createSerialCodeDraft(Item item) {
        String code;
        if (item.getSystemSerial()) {
            code = String.join("", serialPrefix, sequenceDraft);
        } else {
            code = "Pending import from supplier";
        }
        return code;
    }

    private int getSerialQuantity(BigDecimal quantity) {

        if (quantity == null) {
            throw new BusinessException("Quantity is null");
        }

        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Quantity must be greater than 0");
        }

        if (quantity.stripTrailingZeros().scale() > 0) {
            throw new BusinessException("Serial item quantity must be an integer");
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
            throw new BusinessException("ItemId is null for transaction " + transactionId);
        }

        return itemRepo.findByCompanyIdAndId(cid, transaction.getItemId())
                .orElseThrow(() -> new BusinessException("Item not found for transaction " + transactionId));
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
                                                   List<WmsSerial> wmsSerials,
                                                   List<WmsInvTransactionSerial> wmsTransactionSerials,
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
        // delete serial
        serialRepository.deleteByCompanyIdAndTransactionIdIn(context.getCompanyId(), ids);
        // delete serial - transaction
        transactionSerialRepository.deleteByCompanyIdAndTransactionIdIn(context.getCompanyId(), ids);
    }

    private void processUpdateSerialTransaction(
            RequestContext context,
            Long headerId,
            List<WmsSerial> wmsSerials,
            List<WmsInvTransactionSerial> wmsTransactionSerials,
            Set<Long> existingIds) {

        if (existingIds.isEmpty()) {
            return;
        }

        List<InvTransaction> updateTransactions = invTransactionRepo.findAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                existingIds);

        Map<Long, Long> countSerialGroup = getMapCountSerialByTransactionId(context, new ArrayList<>(existingIds));

        Map<Long, List<WmsInvTransactionSerial>> serialByTransactionId = transactionSerialRepository
                .findByCompanyIdAndTransactionIdIn(context.getCompanyId(), new ArrayList<>(existingIds))
                .stream()
                .collect(Collectors.groupingBy(WmsInvTransactionSerial::getTransactionId));

        List<InvTransaction> serialTransactionsToCreate = new ArrayList<>();

        for (InvTransaction transaction : updateTransactions) {

            // Kiêm tra thay doi item
            List<WmsInvTransactionSerial> serials = serialByTransactionId.getOrDefault(
                    transaction.getId(),
                    Collections.emptyList());

            // item thay đổi -> rebuild toàn bộ serial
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

            // tăng quantity -> sinh thêm serial
            if (transactionQuantity > serialQuantity) {

                BigDecimal diff = BigDecimal.valueOf(transactionQuantity - serialQuantity);

                InvTransaction serialTransaction = new InvTransaction();
                BeanUtils.copyProperties(transaction, serialTransaction);
                serialTransaction.setQuantity(diff);

                serialTransactionsToCreate.add(serialTransaction);
            }

            // giảm quantity -> xóa bớt serial cuối
            if (transactionQuantity < serialQuantity) {

                int diff = (int) (serialQuantity - transactionQuantity);

                List<WmsInvTransactionSerial> serialsToDelete = serials
                        .stream()
                        .sorted(Comparator.comparing(WmsInvTransactionSerial::getId).reversed())
                        .limit(diff)
                        .toList();

                List<Long> serialIds = serialsToDelete.stream().map(WmsInvTransactionSerial::getSerialId).toList();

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
                                              List<WmsSerial> wmsSerials,
                                              List<WmsInvTransactionSerial> wmsTransactionSerials) {

        log.info("process createSerialsAndTransactions for headerId {}", headerId);
        for (InvTransaction transaction : transactions) {

            Item item = getItem(context.getCompanyId(), transaction);

            if (Boolean.FALSE.equals(item.getSerialRequired())) {
                continue;
            }

            int quantity = getSerialQuantity(transaction.getQuantity());

            // create serial each item
            for (int i = 0; i < quantity; i++) {

                // Create serial
                String serialCode = createSerialCodeDraft(item);
                WmsSerial serial = WmsSerial.of(context, transaction, item, serialCode, null,"DRAFT");
                wmsSerials.add(serial);

                // Create transaction - serial
                WmsInvTransactionSerial transactionSerial = createTransactionSerial(transaction, serial);
                wmsTransactionSerials.add(transactionSerial);
            }
        }
    }

    private void createTransferTransactionSerialByState(RequestContext context,
                                                        Long headerId,
                                                        String state) {
        List<LotTransaction> lotTransactions = lotTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId).toList();

        Map<String, List<LotTransaction>> lotTransactionsMap = lotTransactions.stream().collect(Collectors.groupingBy(LotTransaction::getRefCode));

        List<WmsInvTransactionSerial> transferTransactionSerials = new ArrayList<>();

        for (Map.Entry<String, List<LotTransaction>> entry : lotTransactionsMap.entrySet()) {

            String refCode = entry.getKey();
            List<LotTransaction> transactions = entry.getValue();

            LotTransaction source = transactions.stream()
                    .filter(transaction -> "source".equals(transaction.getRefType()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException("Missing source LotTransaction for refCode: " + refCode));

            LotTransaction target = transactions.stream()
                    .filter(transaction -> "target".equals(transaction.getRefType()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException("Missing target LotTransaction for refCode: " + refCode));

            // Lay inventory nguon
            List<WmsSerialInventory> sourceInventories = getAvailableInventoriesDetail(
                    context,
                    source.getQuantity().intValueExact(),
                    source.getItemId(),
                    source.getLotId(),
                    source.getSiteId(),
                    source.getWarehouseId());

            // Tao transaction-serial tu inventory nguon
            for (WmsSerialInventory sourceInventory : sourceInventories) {
                WmsInvTransactionSerial transferTransactionSerial = createTransferTransactionSerial(sourceInventory,
                        source, target, headerId, state);

                transferTransactionSerials.add(transferTransactionSerial);
            }

            if ("ACTIVE".equals(state)) {
                for (WmsSerialInventory inventory : sourceInventories) {
                    inventory.setLotId(target.getLotId());
                    inventory.setSiteId(target.getSiteId());
                    inventory.setWarehouseId(target.getWarehouseId());
                    inventory.setLocationId(target.getLocationId());
                }

                // flush inventory to target
                serialInventoryRepository.saveAll(sourceInventories);
            }

        }

        transactionSerialRepository.saveAll(transferTransactionSerials);
    }

}

*/
