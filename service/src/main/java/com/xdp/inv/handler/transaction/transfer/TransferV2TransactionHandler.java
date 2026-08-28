package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import jakarta.transaction.Transactional;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Persistence boundary riêng của TRANSFER V2; không nhận bất kỳ type TRN nào. */
@Component
public class TransferV2TransactionHandler extends BaseGRTransactionHandler {

    private final TransferV2TransactionBusiness business;
    private final RedisLockService redisLockService;
    private final TransferLotSourceResolver lotSourceResolver;

    public TransferV2TransactionHandler(
            TransferV2TransactionBusiness business,
            RedisLockService redisLockService,
            TransferLotSourceResolver lotSourceResolver
    ) {
        this.business = business;
        this.redisLockService = redisLockService;
        this.lotSourceResolver = lotSourceResolver;
    }

    @Override
    public List<String> getTypes() {
        return List.of(ApplicationConstants.TransactionType.TRANSFER.getValue());
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return business;
    }

    /**
     * Giữ khóa tới khi transaction commit/rollback. Ngoài khóa phiếu, khóa cả
     * pricing bucket và kho nguồn/đích để hai phiếu AUTO không cùng phân bổ một
     * snapshot tồn kho.
     */
    @Override
    @Transactional
    public java.util.Map<Long, List<InfoMessageDTO>> processSave(
            RequestContext context,
            InvHeader header,
            TransactionRequest<InvTransactionDTO> request
    ) {
        Map<Long, List<InfoMessageDTO>> messages = new ConcurrentHashMap<>();
        if (request != null && ObjectUtils.isNotEmpty(request.getTransactions())) {
            for (InvTransactionDTO row : request.getTransactions()) {
                if (row == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.invalid_request);
                }
                lotSourceResolver.resolve(context, row, request.isShowError(), messages);
            }
        }
        if (ObjectUtils.isNotEmpty(messages)) {
            return messages;
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(
                buildSaveLockKeys(context, header, request));
        return super.processSave(context, header, request);
    }

    private List<String> buildSaveLockKeys(
            RequestContext context,
            InvHeader header,
            TransactionRequest<InvTransactionDTO> request
    ) {
        Long companyId = context.getCompanyId();
        Set<String> keys = new LinkedHashSet<>();
        keys.add(RedisLockService.LockKeyBuilder.invHeader(companyId, header.getId()));
        if (request == null || ObjectUtils.isEmpty(request.getTransactions())) {
            return List.copyOf(keys);
        }
        for (InvTransactionDTO row : request.getTransactions()) {
            if (row == null) {
                throw new com.xdp.lib.exceptions.BusinessException(
                        ApplicationConstants.ValidationCode.invalid_request);
            }
            addStorageLocks(keys, companyId, row.getItemCode(), row.getSiteCode(), row.getWarehouseCode());
            addStorageLocks(keys, companyId, row.getItemCode(), row.getToSiteCode(), row.getToWarehouseCode());
            if (ObjectUtils.isNotEmpty(row.getLotCode())) {
                keys.add(RedisLockService.LockKeyBuilder.lot(companyId, row.getLotCode()));
            }
        }
        return keys.stream().sorted().toList();
    }

    private void addStorageLocks(
            Set<String> keys,
            Long companyId,
            String itemCode,
            String siteCode,
            String warehouseCode
    ) {
        if (ObjectUtils.isEmpty(itemCode) || ObjectUtils.isEmpty(siteCode)) {
            return;
        }
        keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, itemCode, siteCode));
        if (ObjectUtils.isNotEmpty(warehouseCode)) {
            keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                    companyId, itemCode, siteCode, warehouseCode));
        }
    }

    @Override
    protected IdCollector collectAllCodes(List<InvTransactionDTO> records) {
        IdCollector collector = super.collectAllCodes(records);
        if (ObjectUtils.isEmpty(records)) {
            return collector;
        }
        records.forEach(record -> {
            collector.addSiteCode(record.getToSiteCode());
            collector.addSiteId(record.getToSiteId());
            collector.addWarehouseCode(record.getToWarehouseCode());
            collector.addWarehouseId(record.getToWarehouseId());
            collector.addLocationCode(record.getToLocationCode());
            collector.addLocationId(record.getToLocationId());
        });
        return collector;
    }

    @Override
    protected void postPersist(
            RequestContext context,
            Connection connection,
            RefTransactionResponse response
    ) {
        Set<Long> changedTransactionIds = response.getDeleteTransactionIds();
        if (ObjectUtils.isNotEmpty(changedTransactionIds)) {
            lotTransactionCustomRepo.deleteByTransactionIds(
                    connection, context, changedTransactionIds);
        }
        List<LotTransactionDTO> rows = new ArrayList<>(
                response.getLotTransactionDTOMap().values());
        TransferV2InvariantValidator.validate(response, rows);
        if (ObjectUtils.isNotEmpty(rows)) {
            lotTransactionCustomRepo.processSaveAll(connection, context, rows);
        }
    }
}
