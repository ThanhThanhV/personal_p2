/*
package com.xdp.inv.wms.operation.service;

import com.xdp.inv.mobile.dto.filter.InvAuditMobileFilter;
import com.xdp.inv.mobile.dto.response.InvAuditMobileResponse;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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
    private final ItemRepo itemRepo;
    private final LotTransactionRepo lotTransactionRepo;

    @Transactional(readOnly = true)
    public Page<WmsSerialDetailResponse> search(RequestContext context, WmsSerialFilter filter, Pageable pageable) {

        if (filter.getTransactionId() == null){
            filter.setTransactionIds(List.of(-1L));
        }else {
            List<Long> transactionIds = transactionRepository
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), filter.getTransactionId())
                    .map(InvTransaction::getId)
                    .toList();
            filter.setTransactionIds(transactionIds);
        }

        return serialRepository.search(context.getCompanyId(), filter.getKeyword(), filter.getTransactionIds(), pageable);
    }

    @Transactional
    public void processConfirmReceipt(RequestContext requestContext, Long headerId) {
        log.info("process Confirm Receipt");
        List<InvTransaction> transactions = transactionRepository
                .findByCompanyIdAndInvHeaderId(requestContext.getCompanyId(), headerId).toList();
        if (!transactions.isEmpty()) {
            for (InvTransaction transaction : transactions) {
                confirmReceipt(requestContext, transaction.getId());
            }
        }
    }

    @Transactional
    public void processConfirmIssue(RequestContext requestContext, Long headerId) {
        log.info("process Confirm Issue");
        List<InvTransaction> transactions = transactionRepository
                .findByCompanyIdAndInvHeaderId(requestContext.getCompanyId(), headerId).toList();
        if (!transactions.isEmpty()) {
            for (InvTransaction transaction : transactions) {
                confirmIssue(requestContext, transaction.getId());
            }
        }
    }

    @Transactional
    public void confirmReceipt(RequestContext context, Long transactionId) {

        InvTransaction transaction = transactionRepository.findById(transactionId)
                        .orElseThrow(() -> new BusinessException("Không tìm thấy giao dịch"));
        if (transaction.getItemId() == null){
            throw new BusinessException("Không tìm thấy itemId");
        }
        Item item = itemRepo.findByCompanyIdAndId(context.getCompanyId(), transaction.getItemId()).orElse(null);
        if (item == null){
            throw new BusinessException("Không tìm thấy item");
        }

        int quantity = transaction.getQuantity().intValueExact();
        List<WmsSerial> wmsSerials = new ArrayList<>();
        List<WmsInvTransactionSerial> wmsTransactionSerials = new ArrayList<>();
        List<WmsSerialInventory> wmsSerialInventorysInventorys = new ArrayList<>();

        for (int i = 0; i < quantity; i++) {
            String serialCode = createSerialCode(context.getCompanyId(), item);
            WmsSerial serial = createSerial(context, transaction, serialCode);
            WmsInvTransactionSerial transactionSerial = createTransactionSerial(transaction, serial);
            WmsSerialInventory wmsSerialInventory = createSerialInventory(context, transaction, serial);
            wmsSerials.add(serial);
            wmsTransactionSerials.add(transactionSerial);
            wmsSerialInventorysInventorys.add(wmsSerialInventory);
        }
        // save serial
        if (!wmsSerials.isEmpty()){
            serialRepository.saveAll(wmsSerials);
        }
        // save serial - history
        if (!wmsTransactionSerials.isEmpty()){
            transactionSerialRepository.saveAll(wmsTransactionSerials);
        }
        // save serial inventory`
        if (!wmsSerialInventorysInventorys.isEmpty()){
            serialInventoryRepository.saveAll(wmsSerialInventorysInventorys);
        }
    }

    @Transactional
    public void confirmIssue(RequestContext context, Long transactionId) {

        List<WmsSerialInventory> inventoriesToDel = new ArrayList<>();

        InvTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new BusinessException("Không tìm thấy giao dịch"));

        List<LotTransaction> lotTransactions = lotTransactionRepo
                .findAllByCompanyIdAndInvTransactionIdIn(context.getCompanyId(), Set.of(transactionId));

        if (lotTransactions.isEmpty()){
            throw new BusinessException("Không tìm thay lot can xuat");
        }

        int quantity = transaction.getQuantity().intValueExact();
       // Pageable pageable = PageRequest.of(0, quantity, Sort.by(Sort.Direction.ASC, "id"));

        for (LotTransaction lotTransaction : lotTransactions) {
            Pageable pageable = PageRequest.of(0, lotTransaction.getQuantity().intValueExact(), Sort.by(Sort.Direction.ASC, "id"));
            List<WmsSerialInventory> inventoriesByLot = serialInventoryRepository
                    .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndStateOrderByIdAsc(
                            context.getCompanyId(),
                            transaction.getItemId(),
                            lotTransaction.getLotId(),
                            transaction.getSiteId(),
                            transaction.getWarehouseId(),
                            "AVAILABLE",
                            pageable);
            if (!inventoriesByLot.isEmpty()){
                inventoriesToDel.addAll(inventoriesByLot);
            }
        }


        if (inventoriesToDel.size() < quantity) {
            throw new BusinessException("Không đủ serial tồn kho để xuất");
        }

        List<WmsInvTransactionSerial> transactionSerials = new ArrayList<>(quantity);

        for (WmsSerialInventory inventory : inventoriesToDel) {
            transactionSerials.add(createIssueTransactionSerial(inventory, transactionId));
        }

        transactionSerialRepository.saveAll(transactionSerials);
        // serialInventoryRepository.deleteAllInBatch(inventoriesToDel);
    }

    private WmsSerial createSerial(RequestContext context, InvTransaction transaction, String serialCode) {
        return WmsSerial.of(context, transaction, serialCode);
    }

    private WmsInvTransactionSerial createIssueTransactionSerial(WmsSerialInventory inventory, Long transactionId) {
        WmsInvTransactionSerial transactionSerial = new WmsInvTransactionSerial();
        transactionSerial.setId(SnowflakeId.getInstance().nextId());
        transactionSerial.setTransactionId(transactionId);
        transactionSerial.setSiteId(inventory.getSiteId());
        transactionSerial.setWarehouseId(inventory.getWarehouseId());
        transactionSerial.setLocationId(inventory.getLocationId());
        transactionSerial.setSerialId(inventory.getSerialId());
        transactionSerial.setLotId(inventory.getLotId());
        transactionSerial.setQuantity(BigDecimal.ONE);
        return transactionSerial;
    }

    private WmsInvTransactionSerial createTransactionSerial(InvTransaction transaction, WmsSerial serial) {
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
        if("".equals(serial.getSerialCode())){
            inventory.setState("PENDING");
        }else {
            inventory.setState("AVAILABLE");
        }

        return inventory;
    }

    private String createSerialCode(Long cid, Item item) {
        return Boolean.FALSE.equals(item.getSupplierSerialRequired())
                ? sequenceService.nextSerialCode(cid, serialPrefix)
                : "";
    }

}

*/
