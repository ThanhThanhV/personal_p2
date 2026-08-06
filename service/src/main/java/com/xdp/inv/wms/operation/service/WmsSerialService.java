package com.xdp.inv.wms.operation.service;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.support.SequenceService;
import com.xdp.inv.wms.operation.dto.WmsSerialDetailResponse;
import com.xdp.inv.wms.operation.dto.WmsSerialFilter;
import com.xdp.inv.wms.operation.model.WmsInvTransactionSerial;
import com.xdp.inv.wms.operation.model.WmsSerial;
import com.xdp.inv.wms.operation.model.WmsSerialInventory;
import com.xdp.inv.wms.operation.repository.WmsInvTransactionSerialRepo;
import com.xdp.inv.wms.operation.repository.WmsSerialInventoryRepo;
import com.xdp.inv.wms.operation.repository.WmsSerialRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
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
    private static final String sequenceDraft = "XXXXXX";
    private final ItemRepo itemRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final InvTransactionRepo invTransactionRepo;

    @Transactional(readOnly = true)
    public Page<WmsSerialDetailResponse> search(RequestContext context, WmsSerialFilter filter, Pageable pageable) {

        if (filter.getTransactionId() == null) {
            filter.setTransactionIds(List.of(-1L));
        } else {
            List<Long> transactionIds = transactionRepository
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), filter.getTransactionId())
                    .map(InvTransaction::getId)
                    .toList();
            filter.setTransactionIds(transactionIds);
        }

        return serialRepository.search(
                context.getCompanyId(),
                filter.getKeyword(),
                filter.getTransactionIds(),
                pageable);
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

    private void createSerialsAndTransactions(RequestContext context,
                                              Long headerId,
                                              List<InvTransaction> transactions,
                                              List<WmsSerial> wmsSerials,
                                              List<WmsInvTransactionSerial> wmsTransactionSerials){

        log.info("process createSerialsAndTransactions");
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
                WmsSerial serial = WmsSerial.of(context, transaction, item.getCode(), serialCode, "DRAFT");
                wmsSerials.add(serial);

                // Create transaction - serial
                WmsInvTransactionSerial transactionSerial = createTransactionSerial(transaction, serial);
                wmsTransactionSerials.add(transactionSerial);
            }
        }
    }

    @Transactional
    public void updateReceiptSerialDraft(RequestContext context, Long headerId) {
        log.info("process update serial receipt draft");

        List<WmsSerial> wmsSerials = new ArrayList<>();
        List<WmsInvTransactionSerial> wmsTransactionSerials = new ArrayList<>();

        List<InvTransaction> transactions = getTransactions(context.getCompanyId(), headerId);

        List<Long> transactionIds = transactions.stream()
                .map(InvTransaction::getId)
                .toList();

        List<Long> oldTransactionIds = transactionSerialRepository
                .findByCompanyIdAndHeaderId(context.getCompanyId(), headerId);

        Set<Long> oldSet = new HashSet<>(oldTransactionIds);
        Set<Long> newSet = new HashSet<>(transactionIds);

        Set<Long> addIds = new HashSet<>(newSet);
        addIds.removeAll(oldSet);

        Set<Long> deleteIds = new HashSet<>(oldSet);
        deleteIds.removeAll(newSet);

        Set<Long> existingIds = new HashSet<>(newSet);
        existingIds.retainAll(oldSet);

        if (!addIds.isEmpty()) {
            // create serial by added quantity
            processAddSerialByNewTransactions(context, headerId, transactions, wmsSerials, wmsTransactionSerials, addIds);
        }

        if (!deleteIds.isEmpty()) {
            processDeleteSerialByTransaction(context, deleteIds);
        }

        if (!existingIds.isEmpty()) {

            List<InvTransaction> updateTransactions = invTransactionRepo
                    .findAllByCompanyIdAndIdIn(context.getCompanyId(), existingIds);

            Map<Long, Long> countSerialGroup = getMapCountSerialByTransactionId(context, existingIds.stream().toList());

            List<InvTransaction> serialAndTransactionToAdd = new ArrayList<>();

            for (InvTransaction transaction : updateTransactions) {

                int transactionQuantity = getSerialQuantity(transaction.getQuantity());
                long serialQuantity = countSerialGroup.getOrDefault(transaction.getId(), 0L);

                if (transactionQuantity > serialQuantity){
                    BigDecimal diff = BigDecimal.valueOf(transactionQuantity)
                            .subtract(BigDecimal.valueOf(serialQuantity));


                    InvTransaction serialTransaction = new InvTransaction();
                    BeanUtils.copyProperties(transaction, serialTransaction);
                    serialTransaction.setQuantity(diff);
                    serialAndTransactionToAdd.add(serialTransaction);
                }

                if (transactionQuantity < serialQuantity) {

                    int diff = Math.toIntExact(serialQuantity - transactionQuantity);

                    List<WmsInvTransactionSerial> transactionSerialsToDelete = transactionSerialRepository
                                    .findTopByTransactionIdOrderByIdDesc(
                                            transaction.getId(),
                                            diff
                                    );

                    List<Long> serialIds = transactionSerialsToDelete.stream()
                            .map(WmsInvTransactionSerial::getSerialId)
                            .toList();

                    transactionSerialRepository.deleteAllInBatch(transactionSerialsToDelete);
                    serialRepository.deleteAllByIdInBatch(serialIds);
                }

            }

            createSerialsAndTransactions(context, headerId, serialAndTransactionToAdd,wmsSerials, wmsTransactionSerials);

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

    private void processDeleteSerialByTransaction(RequestContext context, Set<Long> deleteIds){
        List<Long> ids = deleteIds.stream().toList();
        // delete serial
        serialRepository.deleteByCompanyIdAndTransactionIdIn(context.getCompanyId(), ids);
        // delete serial - transaction
        transactionSerialRepository.deleteByCompanyIdAndTransactionIdIn(context.getCompanyId(), ids);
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
            for(WmsSerial serial: serialsDraft){
                String serialCode = createSerialCode(context.getCompanyId(), item);
                serial.setSerialCode(serialCode);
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
        // save serial inventory`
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
                issueTransactionSerials.add(createIssueTransactionSerial(inventory, transaction.getId()));
            }
        }

        transactionSerialRepository.saveAll(issueTransactionSerials);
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

            List<WmsSerialInventory> selectedInventories = getAvailableInventories(context, transaction);

            List<WmsInvTransactionSerial> issueTransactionSerials = transactionSerialRepository
                            .findByCompanyIdAndTransactionIdAndState(
                                    context.getCompanyId(),
                                    transaction.getId(),
                                    "DRAFT");

            issueTransactionSerials.forEach(
                    // TODO ?
                    serial -> serial.setState("ACTIVE")
            );

            // save issue transaction - serial
            issueTransactionSerialsToSave.addAll(issueTransactionSerials);
            // delete inventory
            inventoriesToDel.addAll(selectedInventories);
        }

        transactionSerialRepository.saveAll(issueTransactionSerialsToSave);
        serialInventoryRepository.deleteAllInBatch(inventoriesToDel);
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

            Pageable pageable = PageRequest.of(
                    0,
                    lotTransaction.getQuantity().intValueExact(),
                    Sort.by(Sort.Direction.ASC, "id")
            );

            List<WmsSerialInventory> inventoriesByLot = serialInventoryRepository
                            .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndStateOrderByIdAsc(
                                    context.getCompanyId(),
                                    transaction.getItemId(),
                                    lotTransaction.getLotId(),
                                    transaction.getSiteId(),
                                    transaction.getWarehouseId(),
                                    "AVAILABLE",
                                    pageable);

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
                                                                 Long transactionId) {
        WmsInvTransactionSerial transactionSerial = new WmsInvTransactionSerial();
        transactionSerial.setId(SnowflakeId.getInstance().nextId());
        transactionSerial.setTransactionId(transactionId);
        transactionSerial.setSiteId(inventory.getSiteId());
        transactionSerial.setWarehouseId(inventory.getWarehouseId());
        transactionSerial.setLocationId(inventory.getLocationId());
        transactionSerial.setSerialId(inventory.getSerialId());
        transactionSerial.setLotId(inventory.getLotId());
        transactionSerial.setQuantity(BigDecimal.ONE);
        transactionSerial.setState("DRAFT");
        return transactionSerial;
    }

    private WmsInvTransactionSerial createTransactionSerial(InvTransaction transaction, WmsSerial serial){
        WmsInvTransactionSerial transactionSerial = new WmsInvTransactionSerial();
        transactionSerial.setId(SnowflakeId.getInstance().nextId());
        transactionSerial.setTransactionId(transaction.getId());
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
        return Boolean.FALSE.equals(item.getSerialRequired())
                ? sequenceService.nextSerialCode(cid, serialPrefix)
                : "";
    }

    private String createSerialCodeDraft(Item item) {
        return Boolean.FALSE.equals(item.getSerialRequired())
                ? String.join("", serialPrefix, sequenceDraft)
                : "";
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

    private List<InvTransaction> getTransactions(Long cid, Long headerId){
        List<InvTransaction> transactions = transactionRepository
                .findByCompanyIdAndInvHeaderId(cid, headerId).toList();

        if (transactions.isEmpty()) {
            throw new BusinessException("Transaction not found for header id " + headerId);
        }

        return transactions;
    }

    private Item getItem(Long cid, InvTransaction transaction){

        Long transactionId = transaction.getId();

        if (transaction.getItemId() == null) {
            throw new BusinessException("ItemId is null for transaction " + transactionId);
        }

        return itemRepo.findByCompanyIdAndId(cid, transaction.getItemId())
                .orElseThrow(() -> new BusinessException("Item not found for transaction " + transactionId));
    }

    private Map<Long, Long> getMapCountSerialByTransactionId(RequestContext context, List<Long> transactionIds){

        List<Object[]> countGroupByTransactionId = serialRepository
                .countGroupByTransactionId(context.getCompanyId(), transactionIds);

        return countGroupByTransactionId.stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (Long) row[1]
                ));
    }

}

