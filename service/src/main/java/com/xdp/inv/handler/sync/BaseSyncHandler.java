package com.xdp.inv.handler.sync;

import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@RequiredArgsConstructor
public abstract class BaseSyncHandler implements SyncHandler {

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected ItemClient itemClient;

    @Autowired
    protected InvAccountingService invAccountingService;

    @Autowired
    protected LogSyncDataService logSyncDataService;

    @Autowired
    protected IntegrationService integrationService;

    @Autowired
    protected ExecuteErpMdService executeErpMdService;

    @Autowired
    protected SharedGrTransactionAPI sharedGrTransactionAPI;

    protected CalculationHandlerFactory getCalculationHandlerFactory() {
        return StaticContextAccessor.getBean(CalculationHandlerFactory.class);
    }

    protected void syncErpGL(RequestContext context, InvHeaderDTO invHeaderDTO, List<InvAccountingDTO> invAccountingDTOs) {
        integrationService.syncErpGL(context, invHeaderDTO, invAccountingDTOs);
    }

    protected void copyHeader(RequestContext context, InvHeaderDTO header, boolean isKeepCode) {
        header.setId(SnowflakeId.getInstance().nextId());
        header.setCode(isKeepCode ? header.getCode() : generateCode(context, header));
        header.setCurrency(Optional.ofNullable(header.getCurrency()).orElse("VND"));
        header.setExchangeRate(Objects.equals(header.getCurrency(), "VND") ? 1 : header.getExchangeRate());
        header.setNew(true);
        header.setVersion(0L);
        header.setApplication("scm-po-service");
        header.setCreateDate(context.getRequestTime());
        header.setCreateBy(context.getRequester());
        header.setModifiedDate(context.getRequestTime());
        header.setUpdateBy(context.getRequester());
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
    }

    protected void copyTransaction(RequestContext context, InvHeaderDTO header, InvTransactionDTO transaction, String refHeaderCode, boolean keepRef) {
        if (!keepRef) {
            transaction.setRefId(transaction.getId());
            transaction.setRefCode(transaction.getCode());
        }

        transaction.setRefHeaderCode(Optional.ofNullable(refHeaderCode).orElse(header.getCode()));
        transaction.setId(SnowflakeId.getInstance().nextId());
        transaction.setCode(null);
        transaction.setInvHeaderId(header.getId());
        transaction.setLocationId(Optional.ofNullable(transaction.getLocationId()).orElse(transaction.getWarehouseId()));
        transaction.setTransDate(header.getTransDate());

        transaction.setCreateDate(context.getRequestTime());
        transaction.setCreateBy(context.getRequester());
        transaction.setModifiedDate(context.getRequestTime());
        transaction.setUpdateBy(context.getRequester());
        transaction.setNew(true);
        transaction.setVersion(0L);

        BigDecimal quantity = Optional.ofNullable(transaction.getQuantity())
                .map(BigDecimal::valueOf)
                .orElse(BigDecimal.ZERO);

        BigDecimal unitCost = Optional.ofNullable(transaction.getUnitCost())
                .map(BigDecimal::valueOf)
                .orElse(BigDecimal.ZERO);

        transaction.setTotalAmount(quantity.multiply(unitCost));
    }

    private String generateCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_header,
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), dto.getTransType())
        );
    }

}
