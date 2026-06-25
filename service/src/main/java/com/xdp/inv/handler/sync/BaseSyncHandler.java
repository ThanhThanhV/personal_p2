package com.xdp.inv.handler.sync;

import com.xdp.inv.handler.sync.gr.GrSyncHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.InvAccountingCustomRepo;
import com.xdp.inv.repository.custom.InvHeaderCustomRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseCustomRepo;
import com.xdp.inv.service.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.util.*;

import static com.xdp.inv.utils.ValidateUtils.addMessage;

@Slf4j
@RequiredArgsConstructor
public abstract class BaseSyncHandler implements SyncHandler {

    @Autowired
    protected InvHeaderRepo invHeaderRepo;

    @Autowired
    protected InvHeaderCustomRepo invHeaderCustomRepo;

    @Autowired
    protected InvTransactionCustomRepo invTransactionCustomRepo;

    @Autowired
    protected InvAccountingCustomRepo invAccountingCustomRepo;

    @Autowired
    protected ItemWarehouseCustomRepo itemWarehouseCustomRepo;

    @Autowired
    protected SupportService supportService;

    @Autowired
    protected ConfigService configService;

    @Autowired
    protected ItemClient itemClient;

    @Autowired
    protected InvAccountingService invAccountingService;

    @Autowired
    protected ItemWarehouseService itemWarehouseService;

    @Autowired
    protected LogSyncDataService logSyncDataService;

    @Autowired
    protected IntegrationService integrationService;

    @Autowired
    protected ExecuteErpMdService executeErpMdService;

    @Autowired
    protected SharedGrTransactionAPI sharedGrTransactionAPI;

    @Autowired
    protected CoElementService coElementService;

    @Autowired
    protected WmsEnrichmentService wmsEnrichmentService;

    @Autowired
    protected WmsRequestService wmsRequestService;

    protected CalculationHandlerFactory getCalculationHandlerFactory() {
        return StaticContextAccessor.getBean(CalculationHandlerFactory.class);
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return tenantManager.getCurrentDataSource();
        } catch (Exception e) {
            log.error("---> BaseSyncHandler.getDataSource() ---> Error: {}", e.getMessage(), e);
        }
        return null;
    }

    protected void syncErpGL(RequestContext context, InvHeaderDTO invHeaderDTO, List<InvAccountingDTO> invAccountingDTOs, List<CoElement> elements) {
        integrationService.syncErpGL(context, invHeaderDTO, invAccountingDTOs, elements);
    }

    protected void copyHeader(RequestContext context, InvHeaderDTO header, boolean isKeepCode) {
        String uid = header.getCreateBy();
        if (ObjectUtils.isNotEmpty(uid)) {
            context.setRequester(uid);
        }

        header.setId(SnowflakeId.getInstance().nextId());
        header.setCode(isKeepCode ? header.getCode() : generateCode(context, header));
        header.setDocumentNo(generateDocumentNo(context));
        header.setCurrency(Optional.ofNullable(header.getCurrency()).orElse("VND"));
        header.setExchangeRate(Objects.equals(header.getCurrency(), "VND") ? 1 : header.getExchangeRate());
        header.setNew(true);
        header.setVersion(0L);
        header.setApplication(getApplication(header.getTransType()));
        header.setCreateDate(context.getRequestTime());
        header.setCreateBy(uid);
        header.setModifiedDate(context.getRequestTime());
        header.setUpdateBy(uid);
        header.setStatus(header.isSyncAuto() ? ApplicationConstants.STATUS_APPROVED : ApplicationConstants.STATUS_NEW);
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
        transaction.setCreateBy(header.getCreateBy());
        transaction.setModifiedDate(context.getRequestTime());
        transaction.setUpdateBy(header.getUpdateBy());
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

    private String getApplication(String transType) {
        String application = ApplicationConstants.Application.scm_po_service.getValue();
        if (Set.of(
                TransactionType.GI_SO.getValue(),
                TransactionType.SR.getValue(),
                TransactionType.SI.getValue()
        ).contains(transType)) {
            application = ApplicationConstants.Application.scm_so_service.getValue();
        }

        if (Set.of(
                TransactionType.GR_PO.getValue(),
                TransactionType.GI_RET.getValue()
        ).contains(transType)) {
            application = ApplicationConstants.Application.scm_po_service.getValue();
        }

        return application;
    }

    private String generateCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_header,
                null,
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), dto.getTransType())
        );
    }

    private String generateDocumentNo(RequestContext context) {
        return supportService.generateCode(
                context,
                ApplicationConstants.EntityType.inv_header,
                "document_no",
                null
        );
    }

    protected Map<String, Object> handleProcess(
            RequestContext context,
            boolean syncAuto,
            TransactionType transactionType,
            HeaderRequest request
    ) {
        // 1. Enrich code fields in DTOs before hạch toán to save correct codes to core tables
        try {
            if (wmsEnrichmentService != null) {
                if (request.getInvTransactions() != null) {
                    wmsEnrichmentService.enrichTransactionDTOs(context, request.getInvTransactions());
                }
                if (request.getLotTransactions() != null) {
                    wmsEnrichmentService.enrichLotTransactionDTOs(context, request.getLotTransactions());
                }
            }
        } catch (Exception e) {
            log.warn("Failed to enrich DTO codes in sync pipeline: {}", e.getMessage());
        }

        Map<String, Object> result = new HashMap<>();
        result.put("status", "success");

        if (syncAuto) {
            try {
                result = getCalculationHandlerFactory()
                        .calculateSync(context, transactionType.getValue(), request, false);
            } catch (Exception e) {
                addMessage(result, e.getMessage());
                throw new BusinessException(e.getMessage(), e);
            }
        } else {
            try {
                saveBatchAll(context, request);
            } catch (Exception e) {
                addMessage(result, e.getMessage());
                throw new BusinessException(e.getMessage(), e);
            }
        }

        // 2. Trigger WMS planning / operations generation if sync succeeded
        if ("success".equals(result.get("status")) || !result.containsKey("status")) {
            try {
                if (wmsRequestService != null) {
                    wmsRequestService.processWmsSync(context, request.getHeader(), request.getInvTransactions());
                }
            } catch (Exception e) {
                log.error("Failed to process WMS sync records: {}", e.getMessage(), e);
            }
        }

        return result;
    }

    protected void saveBatchAll(RequestContext context, HeaderRequest request) {
        DataSource dataSource = null;
        Connection connection = null;
        try {
            dataSource = getDataSource(context);
            connection = DataSourceUtils.getConnection(dataSource);
            connection.setAutoCommit(false);

            // Luu du lieu Giao dich
            invTransactionCustomRepo.processSaveAll(connection, context, request.getInvTransactions());

            // Luu du lieu Tai khoan
            invAccountingCustomRepo.processSaveAll(connection, context, request.getInvAccountings());

            // Luu du lieu Phieu
            invHeaderCustomRepo.processSave(connection, context, request.getHeader());

            // Luu du lieu khac
            saveBatchOtherAll(connection, context, request);

            connection.commit();
        } catch (Exception e) {
            log.error("---> {}.calculate() ---> Catch: {}", GrSyncHandler.class.getSimpleName(), e.getMessage(), e);
            throw new BusinessException("1997", e.getMessage());
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }

        // Luu InvHeader
        invHeaderRepo.updateTotalAmount(context.getCompanyId(), request.getHeader().getId());
    }

    protected void saveBatchOtherAll(Connection connection, RequestContext context, HeaderRequest request) {
        log.info("---> BaseSyncHandler.saveBatchOtherAll() ---> Init...");
    }

}
