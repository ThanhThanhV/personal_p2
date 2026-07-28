package com.xdp.inv.wms.operation.service;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.support.SequenceService;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;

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

    @Transactional
    public void confirmReceipt(RequestContext context, Long transactionId) {

        InvTransaction transaction = transactionRepository.findById(transactionId)
                        .orElseThrow(() -> new BusinessException("Không tìm thấy giao dịch"));

        int quantity = transaction.getQuantity().intValueExact();

        for (int i = 0; i < quantity; i++) {

            String serialCode = sequenceService.nextSerialCode(context.getCompanyId(), serialPrefix);
            WmsSerial serial = createSerial(context, transaction, serialCode);
            WmsInvTransactionSerial transactionSerial = createTransactionSerial(transaction, serial);
            createSerialInventory(context, transaction, serial);
        }
    }

    @Transactional
    public void confirmIssue(
            RequestContext context,
            Long transactionId
    ) {
        InvTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new BusinessException(
                        "Không tìm thấy giao dịch"
                ));

        int quantity = transaction.getQuantity().intValueExact();

        List<WmsSerialInventory> inventories = serialInventoryRepository
                               .findByCompanyIdAndItemIdAndLotIdAndSiteIdAndWarehouseIdAndState(
                                context.getCompanyId(),
                                transaction.getItemId(),
                                transaction.getLotId(),
                                transaction.getSiteId(),
                                transaction.getWarehouseId(),
                                       "AVAILABLE");

        if (inventories.size() < quantity) {
            throw new BusinessException("Không đủ serial tồn kho để xuất");
        }

        for (int i = 0; i < quantity; i++) {

            WmsSerialInventory inventory = inventories.get(i);
            WmsSerial serial = serialRepository.findById(inventory.getSerialId())
                    .orElseThrow(() -> new BusinessException("Không tìm thấy serial"));

            // Tạo mới quan hệ serial với transaction xuất
            createTransactionSerial(transaction, serial);

            // Serial không còn tồn kho
            serialInventoryRepository.delete(inventory);
        }
    }

    private WmsSerial createSerial(RequestContext context, InvTransaction transaction, String serialCode) {

        WmsSerial serial = new WmsSerial();
        serial.setId(SnowflakeId.getInstance().nextId());
        serial.setCompanyId(context.getCompanyId());
        serial.setItemId(transaction.getItemId());
        serial.setLotId(transaction.getLotId());
        serial.setSerialCode(serialCode);
        return serialRepository.save(serial);
    }

    private WmsInvTransactionSerial createTransactionSerial(InvTransaction transaction, WmsSerial serial) {

        WmsInvTransactionSerial transactionSerial = new WmsInvTransactionSerial();

        transactionSerial.setId(SnowflakeId.getInstance().nextId());
        transactionSerial.setTransactionId(transaction.getId());
        transactionSerial.setSerialId(serial.getId());
        transactionSerial.setQuantity(BigDecimal.ONE);
        return transactionSerialRepository.save(transactionSerial);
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
        inventory.setLotId(serial.getLotId());
        inventory.setSiteId(transaction.getSiteId());
        inventory.setWarehouseId(transaction.getWarehouseId());
        inventory.setLocationId(transaction.getLocationId());
        inventory.setQuantity(BigDecimal.ONE);
        inventory.setState("AVAILABLE");

        return serialInventoryRepository.save(inventory);
    }

}

