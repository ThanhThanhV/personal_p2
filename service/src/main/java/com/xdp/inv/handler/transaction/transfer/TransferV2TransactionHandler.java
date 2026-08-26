package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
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
import java.util.List;
import java.util.Set;

/** Persistence boundary riêng của TRANSFER V2; không nhận bất kỳ type TRN nào. */
@Component
public class TransferV2TransactionHandler extends BaseGRTransactionHandler {

    private final TransferV2TransactionBusiness business;
    private final RedisLockService redisLockService;

    public TransferV2TransactionHandler(
            TransferV2TransactionBusiness business,
            RedisLockService redisLockService
    ) {
        this.business = business;
        this.redisLockService = redisLockService;
    }

    @Override
    public List<String> getTypes() {
        return List.of(ApplicationConstants.TransactionType.TRANSFER.getValue());
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return business;
    }

    /** Tuần tự hóa việc sửa cùng một phiếu với luồng gửi/phê duyệt trên mọi pod. */
    @Override
    @Transactional
    public java.util.Map<Long, List<InfoMessageDTO>> processSave(
            RequestContext context,
            InvHeader header,
            TransactionRequest<InvTransactionDTO> request
    ) {
        String documentLock = RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(), header.getId());
        return redisLockService.executeMultiLock(
                List.of(documentLock),
                () -> super.processSave(context, header, request),
                2,
                100
        );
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
