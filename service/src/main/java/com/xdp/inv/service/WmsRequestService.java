package com.xdp.inv.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.repository.custom.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.dto.InvRequestLineDTO;
import com.xdp.scm_inv.sdk.dto.InvOperationLineDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsRequestService {

    private final WmsConfigService wmsConfigService;
    private final WmsEnrichmentService wmsEnrichmentService;
    
    private final InvRequestHeaderRepo requestHeaderRepo;
    private final InvRequestLineRepo requestLineRepo;
    private final InvRequestLineCustomRepo requestLineCustomRepo;
    
    private final InvOperationHeaderRepo operationHeaderRepo;
    private final InvOperationLineRepo operationLineRepo;
    private final InvOperationLineCustomRepo operationLineCustomRepo;
    
    private final TenantManager tenantManager;

    @Transactional
    public void processWmsSync(RequestContext context, InvHeaderDTO headerDTO, List<InvTransactionDTO> transactionDTOs) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null) return;

        // 1. Process Request Planning (Layer 3)
        if (config.isEnableRequestPlanning()) {
            try {
                createOrUpdateRequestPlanning(context, headerDTO, transactionDTOs);
            } catch (Exception e) {
                log.error("Failed to create/update WMS Request Planning: {}", e.getMessage(), e);
            }
        }

        // 2. Process Warehouse Logistics Operations (Layer 2 Put-away / Picking)
        if (config.isEnableWarehouseLogistics()) {
            try {
                createOrUpdateWarehouseOperations(context, headerDTO, transactionDTOs);
            } catch (Exception e) {
                log.error("Failed to create/update WMS Operations: {}", e.getMessage(), e);
            }
        }
    }

    private void createOrUpdateRequestPlanning(RequestContext context, InvHeaderDTO headerDTO, List<InvTransactionDTO> transactions) throws SQLException {
        if (CollectionUtils.isEmpty(transactions)) return;

        String refCode = headerDTO.getRefCode();
        if (refCode == null) {
            log.warn("WMS Planning Request requires refCode from incoming sync header.");
            return;
        }

        String refType = "PO";
        String reqType = "REQ-GR";
        if (Set.of(
                ApplicationConstants.TransactionType.GI_SO.getValue(),
                ApplicationConstants.TransactionType.SI.getValue()
        ).contains(headerDTO.getTransType())) {
            refType = "SO";
            reqType = "REQ-GI";
        }

        // Check if request header already exists to ensure idempotency
        String requestCode = "REQ-" + refType + "-" + refCode;
        Optional<InvRequestHeader> existingHeaderOpt = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), requestCode);
        if (existingHeaderOpt.isPresent()) {
            log.info("WMS Request Planning header {} already exists, skipping creation.", requestCode);
            return;
        }

        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        InvRequestHeader requestHeader = InvRequestHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(requestCode)
                .type(reqType)
                .refType(refType)
                .refCode(refCode)
                .status(ApplicationConstants.STATUS_NEW) // STATUS_NEW = 5
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();

        requestHeaderRepo.save(requestHeader);

        List<InvRequestLine> requestLines = new ArrayList<>();
        List<InvRequestLineDTO> requestLineDTOs = new ArrayList<>();

        for (InvTransactionDTO tx : transactions) {
            InvRequestLine line = InvRequestLine.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .requestCode(requestCode)
                    .reqQuantity(tx.getQuantity())
                    .executedQuantity(0.0)
                    .unit(tx.getUnit())
                    .status(ApplicationConstants.STATUS_NEW)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();
            requestLines.add(line);
        }

        // Enrich codes (resolving IDs to codes)
        wmsEnrichmentService.enrichRequestLinesFromDTOs(context, requestLines, transactions);

        // Convert enriched entity lines back to DTOs for batch custom repository saving
        for (InvRequestLine line : requestLines) {
            InvRequestLineDTO dto = InvRequestLineDTO.builder()
                    .id(line.getId())
                    .companyId(line.getCompanyId())
                    .requestCode(line.getRequestCode())
                    .itemCode(line.getItemCode())
                    .reqQuantity(line.getReqQuantity())
                    .executedQuantity(line.getExecutedQuantity())
                    .unit(line.getUnit())
                    .warehouseCode(line.getWarehouseCode())
                    .locationCode(line.getLocationCode())
                    .lotCode(line.getLotCode())
                    .status(line.getStatus())
                    .createBy(line.getCreateBy())
                    .updateBy(line.getUpdateBy())
                    .createDate(line.getCreateDate())
                    .modifiedDate(line.getModifiedDate())
                    .version(line.getVersion())
                    .isNew(true)
                    .build();
            requestLineDTOs.add(dto);
        }

        // Save batch using Connection
        Connection connection = null;
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            DataSource dataSource = tenantManager.getCurrentDataSource();
            connection = org.springframework.jdbc.datasource.DataSourceUtils.getConnection(dataSource);
            requestLineCustomRepo.processSaveAll(connection, context, requestLineDTOs);
        } catch (com.xdp.lib.tenant.TenantNotFoundException e) {
            log.error("Tenant not found when saving request lines: {}", context.getCompanyId(), e);
            throw new RuntimeException(e);
        } finally {
            if (connection != null) {
                // connection is managed by Spring DataSourceUtils, so do not close it explicitly if transaction is active,
                // Spring will handle releasing it.
            }
        }

        log.info("Successfully created WMS Planning Request {} with {} lines", requestCode, requestLines.size());
    }

    private void createOrUpdateWarehouseOperations(RequestContext context, InvHeaderDTO headerDTO, List<InvTransactionDTO> transactions) throws SQLException {
        if (CollectionUtils.isEmpty(transactions)) return;

        String refCode = headerDTO.getRefCode();
        if (refCode == null) return;

        String refType = "PO";
        String opType = "PUTAWAY"; // PO Sync receives GR -> PUTAWAY
        if (Set.of(
                ApplicationConstants.TransactionType.GI_SO.getValue(),
                ApplicationConstants.TransactionType.SI.getValue()
        ).contains(headerDTO.getTransType())) {
            refType = "SO";
            opType = "PICKING"; // SO Sync issues GI -> PICKING
        }

        String requestCode = "REQ-" + refType + "-" + refCode;
        String opCode = opType + "-" + refCode;

        // Check if operation header already exists to ensure idempotency
        Optional<InvOperationHeader> existingHeaderOpt = operationHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), opCode);
        if (existingHeaderOpt.isPresent()) {
            log.info("WMS Logistics Operation header {} already exists, skipping creation.", opCode);
            return;
        }

        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        InvOperationHeader operationHeader = InvOperationHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(opCode)
                .type(opType)
                .refRequestCode(requestCode)
                .refVoucherCode(headerDTO.getCode())
                .status(ApplicationConstants.STATUS_NEW) // STATUS_NEW = 5 (PENDING)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();

        operationHeaderRepo.save(operationHeader);

        List<InvOperationLine> operationLines = new ArrayList<>();
        List<InvOperationLineDTO> operationLineDTOs = new ArrayList<>();

        for (InvTransactionDTO tx : transactions) {
            InvOperationLine line = InvOperationLine.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .operationCode(opCode)
                    .targetQuantity(tx.getQuantity())
                    .actualQuantity(0.0)
                    .status(ApplicationConstants.STATUS_NEW)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();
            
            operationLines.add(line);
        }

        // Enrich codes (resolving IDs to codes)
        wmsEnrichmentService.enrichOperationLinesFromDTOs(context, operationLines, transactions);

        // Convert enriched entity lines back to DTOs for batch custom repository saving
        for (InvOperationLine line : operationLines) {
            InvOperationLineDTO dto = InvOperationLineDTO.builder()
                    .id(line.getId())
                    .companyId(line.getCompanyId())
                    .operationCode(line.getOperationCode())
                    .itemCode(line.getItemCode())
                    .fromLocationCode(line.getFromLocationCode())
                    .toLocationCode(line.getToLocationCode())
                    .targetQuantity(line.getTargetQuantity())
                    .actualQuantity(line.getActualQuantity())
                    .lotCode(line.getLotCode())
                    .status(line.getStatus())
                    .createBy(line.getCreateBy())
                    .updateBy(line.getUpdateBy())
                    .createDate(line.getCreateDate())
                    .modifiedDate(line.getModifiedDate())
                    .version(line.getVersion())
                    .isNew(true)
                    .build();
            operationLineDTOs.add(dto);
        }

        // Save batch using Connection
        Connection connection = null;
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            DataSource dataSource = tenantManager.getCurrentDataSource();
            connection = org.springframework.jdbc.datasource.DataSourceUtils.getConnection(dataSource);
            operationLineCustomRepo.processSaveAll(connection, context, operationLineDTOs);
        } catch (com.xdp.lib.tenant.TenantNotFoundException e) {
            log.error("Tenant not found when saving operation lines: {}", context.getCompanyId(), e);
            throw new RuntimeException(e);
        } finally {
            if (connection != null) {
                // managed by Spring
            }
        }

        log.info("Successfully created WMS Logistics Operation {} with {} lines", opCode, operationLines.size());
    }
}
