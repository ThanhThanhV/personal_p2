package com.xdp.inv.service;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialDetailResponse;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.support.SequenceService;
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
public class SerialService {

    private final InvTransactionRepo transactionRepository;
    private final SerialRepo serialRepository;
    private final InvTransactionSerialRepo transactionSerialRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SequenceService sequenceService;
    private static final String SERIAL_PREFIX = "serial_";
    private final ItemRepo itemRepo;
    private final LotTransactionRepo lotTransactionRepo;

    @Transactional(readOnly = true)
    public Page<SerialDetailResponse> search(RequestContext context, SerialFilter filter, Pageable pageable) {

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
        List<Serial> serials = new ArrayList<>();
        List<InvTransactionSerial> transactionSerials = new ArrayList<>();
        List<SerialInventory> serialInventories = new ArrayList<>();

        for (int i = 0; i < quantity; i++) {
            String serialCode = createSerialCode(context.getCompanyId(), item);
            Serial serial = createSerial(context, transaction, serialCode);
            InvTransactionSerial transactionSerial = createTransactionSerial(transaction, serial);
            SerialInventory serialInventory = createSerialInventory(context, transaction, serial);
            serials.add(serial);
            transactionSerials.add(transactionSerial);
            serialInventories.add(serialInventory);
        }
        // save serial
        if (!serials.isEmpty()){
            serialRepository.saveAll(serials);
        }
        // save serial - history
        if (!transactionSerials.isEmpty()){
            transactionSerialRepository.saveAll(transactionSerials);
        }
        // save serial inventory`
        if (!serialInventories.isEmpty()){
            serialInventoryRepository.saveAll(serialInventories);
        }
    }

    @Transactional
    public void confirmIssue(RequestContext context, Long transactionId) {

        List<SerialInventory> inventoriesToDel = new ArrayList<>();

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
            List<SerialInventory> inventoriesByLot = serialInventoryRepository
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

        List<InvTransactionSerial> transactionSerials = new ArrayList<>(quantity);

        for (SerialInventory inventory : inventoriesToDel) {
            transactionSerials.add(createIssueTransactionSerial(inventory, transactionId));
        }

        transactionSerialRepository.saveAll(transactionSerials);
        // serialInventoryRepository.deleteAllInBatch(inventoriesToDel);
    }

    private Serial createSerial(RequestContext context, InvTransaction transaction, String serialCode) {
        return Serial.of(context, transaction, serialCode);
    }

    private InvTransactionSerial createIssueTransactionSerial(SerialInventory inventory, Long transactionId) {
        InvTransactionSerial transactionSerial = new InvTransactionSerial();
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

    private InvTransactionSerial createTransactionSerial(InvTransaction transaction, Serial serial) {
        InvTransactionSerial transactionSerial = new InvTransactionSerial();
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
        if("".equals(serial.getSerialCode())){
            inventory.setState("PENDING");
        }else {
            inventory.setState("AVAILABLE");
        }

        return inventory;
    }

    private String createSerialCode(Long cid, Item item) {
        return Boolean.FALSE.equals(item.getSupplierSerialRequired())
                ? sequenceService.nextSerialCode(cid, SERIAL_PREFIX)
                : "";
    }

}
