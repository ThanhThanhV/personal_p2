package com.xdp.inv.wms.request.service;

import com.xdp.inv.model.InvRequestHeader;
import com.xdp.inv.model.InvRequestLine;
import com.xdp.inv.repository.InvRequestHeaderRepo;
import com.xdp.inv.repository.InvRequestLineRepo;
import com.xdp.inv.repository.custom.InvRequestLineCustomRepo;
import com.xdp.inv.service.WmsConfigService;
import com.xdp.inv.service.WmsEnrichmentService;
import com.xdp.inv.wms.request.dto.WmsRequestDetailDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderRefDTO;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.RefUsageRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvRequestHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvRequestLineDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.workflow.sdk.service.WorkflowService;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsRequestService {

    private final WmsConfigService wmsConfigService;
    private final WmsEnrichmentService wmsEnrichmentService;
    
    private final InvRequestHeaderRepo requestHeaderRepo;
    private final InvRequestLineRepo requestLineRepo;
    private final InvRequestLineCustomRepo requestLineCustomRepo;
    
    private final TenantManager tenantManager;
    private final WorkflowService workflowService;
    private final WmsRequestTransitionService wmsRequestTransitionService;
    private final InvAuditRepo invAuditRepo;
    private final InvAuditDetailRepo invAuditDetailRepo;
    private final RefUsageRepo refUsageRepo;

    // --- KAFKA SYNC OPERATIONS ---
    @Transactional
    public void processWmsSync(RequestContext context, InvHeaderDTO headerDTO, List<InvTransactionDTO> transactionDTOs) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null) return;

        // Process Request Planning (Layer 3)
        if (config.isEnableRequestPlanning()) {
            try {
                createOrUpdateRequestPlanning(context, headerDTO, transactionDTOs);
            } catch (Exception e) {
                log.error("Failed to create/update WMS Request Planning: {}", e.getMessage(), e);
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

        InvRequestHeader requestHeader = InvRequestHeader.of(context, requestCode, reqType, refType, refCode);
        requestHeaderRepo.save(requestHeader);

        List<InvRequestLine> requestLines = new ArrayList<>();
        List<InvRequestLineDTO> requestLineDTOs = new ArrayList<>();

        for (InvTransactionDTO tx : transactions) {
            InvRequestLine line = InvRequestLine.of(context, requestCode, tx);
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
                    .reqQuantity(line.getReqQuantity() != null ? line.getReqQuantity().doubleValue() : null)
                    .executedQuantity(line.getExecutedQuantity() != null ? line.getExecutedQuantity().doubleValue() : null)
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
                // Spring DataSourceUtils manages releasing connection
            }
        }

        log.info("Successfully created WMS Planning Request {} with {} lines", requestCode, requestLines.size());
    }

    // --- MANUAL CRUD OPERATIONS ---
    @Transactional
    public WmsRequestDetailDTO createRequest(RequestContext context, InvRequestHeaderDTO headerDTO, List<InvRequestLineDTO> lineDTOs) {
        if (headerDTO == null || CollectionUtils.isEmpty(lineDTOs)) {
            throw new BusinessException("Request header and lines are required");
        }

        // Check if code is already taken
        Optional<InvRequestHeader> existingHeader = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), headerDTO.getCode());
        if (existingHeader.isPresent()) {
            throw new BusinessException(String.format("Planning Request code %s already exists", headerDTO.getCode()));
        }

        Instant now = Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        InvRequestHeader header = InvRequestHeader.of(context, headerDTO);
        InvRequestHeader savedHeader = requestHeaderRepo.save(header);

        List<InvRequestLine> lines = lineDTOs.stream()
                .map(dto -> InvRequestLine.of(context, savedHeader.getCode(), dto))
                .collect(Collectors.toList());

        List<InvRequestLine> savedLines = requestLineRepo.saveAll(lines);

        return buildDetailDTO(savedHeader, savedLines);
    }

    @Transactional
    public WmsRequestDetailDTO updateRequest(RequestContext context, Long id, InvRequestHeaderDTO headerDTO, List<InvRequestLineDTO> lineDTOs) {
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", id)));

        // Only allow editing in NEW / PENDING state
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot edit Planning Request in status %s", header.getStatus()));
        }

        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        header.setType(headerDTO.getType());
        header.setRefType(headerDTO.getRefType());
        header.setRefCode(headerDTO.getRefCode());
        header.setUpdateBy(updater);
        header.setModifiedDate(now);

        InvRequestHeader savedHeader = requestHeaderRepo.save(header);

        // Delete old lines
        List<InvRequestLine> existingLines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (!CollectionUtils.isEmpty(existingLines)) {
            requestLineRepo.deleteAll(existingLines);
        }

        // Save new lines
        List<InvRequestLine> lines = lineDTOs.stream().map(dto -> InvRequestLine.builder()
                .id(dto.getId() != null ? dto.getId() : SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .requestCode(savedHeader.getCode())
                .itemCode(dto.getItemCode())
                .reqQuantity(dto.getReqQuantity() != null ? BigDecimal.valueOf(dto.getReqQuantity()) : BigDecimal.ZERO)
                .executedQuantity(dto.getExecutedQuantity() != null ? BigDecimal.valueOf(dto.getExecutedQuantity()) : BigDecimal.ZERO)
                .unit(dto.getUnit())
                .warehouseCode(dto.getWarehouseCode())
                .locationCode(dto.getLocationCode())
                .lotCode(dto.getLotCode())
                .status(savedHeader.getStatus())
                .createBy(updater)
                .updateBy(updater)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build()
        ).collect(Collectors.toList());

        List<InvRequestLine> savedLines = requestLineRepo.saveAll(lines);

        return buildDetailDTO(savedHeader, savedLines);
    }

    @Transactional
    public void deleteRequest(RequestContext context, Long id) {
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", id)));

        // Only allow deletion in NEW / PENDING state
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot delete Planning Request in status %s", header.getStatus()));
        }

        List<InvRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (!CollectionUtils.isEmpty(lines)) {
            requestLineRepo.deleteAll(lines);
        }

        requestHeaderRepo.delete(header);
        log.info("Deleted WMS Planning Request: {}", header.getCode());
    }

    public WmsRequestDetailDTO getRequestDetail(RequestContext context, Long id, Boolean pendingOnly) {
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", id)));

        List<InvRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (Boolean.TRUE.equals(pendingOnly)) {
            lines = lines.stream()
                    .filter(line -> line.getExecutedQuantity() == null || line.getReqQuantity().compareTo(line.getExecutedQuantity()) > 0)
                    .collect(Collectors.toList());
        }
        return buildDetailDTO(header, lines);
    }

    public WmsRequestDetailDTO getRequestDetailByCode(RequestContext context, String code, Boolean pendingOnly) {
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), code)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request code %s not found", code)));

        List<InvRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (Boolean.TRUE.equals(pendingOnly)) {
            lines = lines.stream()
                    .filter(line -> line.getExecutedQuantity() == null || line.getReqQuantity().compareTo(line.getExecutedQuantity()) > 0)
                    .collect(Collectors.toList());
        }
        return buildDetailDTO(header, lines);
    }

    public Page<InvRequestHeaderDTO> searchRequests(RequestContext context, String keyword, String type, Integer status, Pageable pageable) {
        Page<InvRequestHeader> page = requestHeaderRepo.search(context.getCompanyId(), keyword, type, status, pageable);
        List<InvRequestHeaderDTO> dtos = page.getContent().stream()
                .map(this::mapHeaderToDTO)
                .collect(Collectors.toList());
        return new PageImpl<>(dtos, pageable, page.getTotalElements());
    }

    // --- MAPPING HELPERS ---
    private WmsRequestDetailDTO buildDetailDTO(InvRequestHeader header, List<InvRequestLine> lines) {
        InvRequestHeaderDTO headerDTO = mapHeaderToDTO(header);
        List<InvRequestLineDTO> lineDTOs = lines.stream()
                .map(this::mapLineToDTO)
                .collect(Collectors.toList());

        return WmsRequestDetailDTO.builder()
                .header(headerDTO)
                .lines(lineDTOs)
                .build();
    }

    private InvRequestHeaderDTO mapHeaderToDTO(InvRequestHeader entity) {
        InvRequestHeaderDTO dto = InvRequestHeaderDTO.builder()
                .id(entity.getId())
                .companyId(entity.getCompanyId())
                .code(entity.getCode())
                .type(entity.getType())
                .refType(entity.getRefType())
                .refCode(entity.getRefCode())
                .status(entity.getStatus())
                .createBy(entity.getCreateBy())
                .updateBy(entity.getUpdateBy())
                .createDate(entity.getCreateDate())
                .modifiedDate(entity.getModifiedDate())
                .version(entity.getVersion())
                .build();
        return dto;
    }

    private InvRequestLineDTO mapLineToDTO(InvRequestLine entity) {
        InvRequestLineDTO dto = InvRequestLineDTO.builder()
                .id(entity.getId())
                .companyId(entity.getCompanyId())
                .requestCode(entity.getRequestCode())
                .itemCode(entity.getItemCode())
                .reqQuantity(entity.getReqQuantity() != null ? entity.getReqQuantity().doubleValue() : null)
                .executedQuantity(entity.getExecutedQuantity() != null ? entity.getExecutedQuantity().doubleValue() : null)
                .unit(entity.getUnit())
                .warehouseCode(entity.getWarehouseCode())
                .locationCode(entity.getLocationCode())
                .lotCode(entity.getLotCode())
                .status(entity.getStatus())
                .createBy(entity.getCreateBy())
                .updateBy(entity.getUpdateBy())
                .createDate(entity.getCreateDate())
                .modifiedDate(entity.getModifiedDate())
                .version(entity.getVersion())
                .build();
        return dto;
    }

    // --- WORKFLOW INTEGRATIONS ---
    @Transactional
    public InvRequestHeader startRequest(RequestContext context, Long id) {
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", id)));

        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus())) {
            throw new BusinessException("Planning Request is not in NEW state");
        }

        String entity = com.xdp.scm_inv.sdk.utils.StringUtils.toEntityName(InvRequestHeader.class);
        java.util.Map<String, Object> variables = com.xdp.inv.utils.MapUtils.processMapperData(io.vertx.core.json.JsonObject.mapFrom(header).getMap());
        workflowService.startRequest(context, header.getId(), entity, "WMS_REQUEST", header.getCode(), variables);

        header.setStatus(ApplicationConstants.STATUS_PENDING);
        header.setModifiedDate(Instant.now());
        return requestHeaderRepo.save(header);
    }

    @Transactional
    public InvRequestHeader cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", rootId)));

        // Run transition reject/cancel logic
        wmsRequestTransitionService.reject(context, header.getId());

        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(Instant.now());
        return requestHeaderRepo.save(header);
    }

    @Transactional
    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request ID %s not found", rootId)));

        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException("Planning Request is not in PENDING state");
        }

        if (status.equals(ApplicationConstants.STATUS_APPROVED)) {
            wmsRequestTransitionService.approve(context, header.getId());
        } else if (status.equals(ApplicationConstants.STATUS_REJECTED)) {
            wmsRequestTransitionService.reject(context, header.getId());
        } else {
            header.setStatus(status);
            header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
            header.setModifiedDate(Instant.now());
            requestHeaderRepo.save(header);
        }
    }

    public Page<WmsRequestHeaderRefDTO> getReferenceHeaders(RequestContext context, String type, String keyword, Pageable pageable) {
        if ("REQ-ADJ".equalsIgnoreCase(type) || "AUDIT".equalsIgnoreCase(type)) {
            // Search active audits (status = 1 / APPROVED)
            Page<InvAudit> auditsPage = invAuditRepo.searchActiveAudits(context.getCompanyId(), 1, keyword, pageable);
            List<WmsRequestHeaderRefDTO> dtos = auditsPage.getContent().stream()
                    .map(audit -> WmsRequestHeaderRefDTO.builder()
                            .id(audit.getId())
                            .code(audit.getCode())
                            .type("AUDIT")
                            .refType("AUDIT")
                            .refCode(audit.getCode())
                            .warehouseCode(audit.getWarehouseCode())
                            .name(audit.getName())
                            .status(audit.getStatus())
                            .build())
                    .collect(Collectors.toList());
            return new PageImpl<>(dtos, pageable, auditsPage.getTotalElements());
        } else {
            // Search standard WMS requests of specific type
            Page<InvRequestHeader> page = requestHeaderRepo.search(context.getCompanyId(), keyword, type, 1, pageable); // status = 1 (APPROVED)
            List<WmsRequestHeaderRefDTO> dtos = page.getContent().stream()
                    .map(header -> WmsRequestHeaderRefDTO.builder()
                            .id(header.getId())
                            .code(header.getCode())
                            .type(header.getType())
                            .refType(header.getRefType())
                            .refCode(header.getRefCode())
                            .status(header.getStatus())
                            .build())
                    .collect(Collectors.toList());
            return new PageImpl<>(dtos, pageable, page.getTotalElements());
        }
    }

    public List<WmsRequestLineRefDTO> getReferenceLines(RequestContext context, String requestCode, Boolean pendingOnly) {
        Optional<InvAudit> auditOpt = invAuditRepo.getByCode(context.getCompanyId(), requestCode);
        if (auditOpt.isPresent()) {
            InvAudit audit = auditOpt.get();
            // Load all audit details
            List<InvAuditDetail> details = invAuditDetailRepo.findAll().stream()
                    .filter(d -> d.getAuditId().equals(audit.getId()))
                    .collect(Collectors.toList());

            if (Boolean.TRUE.equals(pendingOnly)) {
                // For audits, "pendingOnly" means discrepancy is not zero, and it has not been fully adjusted yet
                details = details.stream()
                        .filter(d -> d.getDiscrepancy() != null && d.getDiscrepancy().compareTo(BigDecimal.ZERO) != 0)
                        .collect(Collectors.toList());
            }

            List<WmsRequestLineRefDTO> refDTOs = new ArrayList<>();
            for (InvAuditDetail detail : details) {
                // Calculate executed (already adjusted) quantity by querying RefUsage
                double executed = refUsageRepo.findByCompanyIdAndSourceLineId(context.getCompanyId(), detail.getId())
                        .stream().mapToDouble(u -> u.getQuantity().doubleValue()).sum();

                double discrepancyVal = detail.getDiscrepancy() != null ? Math.abs(detail.getDiscrepancy().doubleValue()) : 0.0;

                if (Boolean.TRUE.equals(pendingOnly) && executed >= discrepancyVal) {
                    continue; // Skip if already fully adjusted
                }

                WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.builder()
                        .id(detail.getId())
                        .itemCode(detail.getItemCode())
                        .reqQuantity(discrepancyVal)
                        .executedQuantity(executed)
                        .unit(detail.getUnit())
                        .warehouseCode(audit.getWarehouseCode())
                        .locationCode(null)
                        .lotCode(detail.getLotCode())
                        .build();
                refDTOs.add(dto);
            }
            return refDTOs;
        }

        InvRequestHeader header = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), requestCode)
                .orElseThrow(() -> new BusinessException(String.format("Planning Request / Audit code %s not found", requestCode)));

        List<InvRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        
        if (Boolean.TRUE.equals(pendingOnly)) {
            lines = lines.stream()
                    .filter(line -> line.getExecutedQuantity() == null || line.getReqQuantity().compareTo(line.getExecutedQuantity()) > 0)
                    .collect(Collectors.toList());
        }

        List<WmsRequestLineRefDTO> refDTOs = new ArrayList<>();

        if ("REQ-TRN".equalsIgnoreCase(header.getType()) || "TRANSFER_REQ".equalsIgnoreCase(header.getRefType())) {
            // For TRN: pair up lines on same itemCode into a single DTO line
            java.util.Map<String, List<InvRequestLine>> groupedByItem = lines.stream()
                    .collect(Collectors.groupingBy(InvRequestLine::getItemCode));

            for (java.util.Map.Entry<String, List<InvRequestLine>> entry : groupedByItem.entrySet()) {
                List<InvRequestLine> itemLines = entry.getValue();
                if (itemLines.size() >= 2) {
                    InvRequestLine sourceLine = itemLines.get(0);
                    InvRequestLine targetLine = itemLines.get(1);

                    WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.builder()
                            .id(sourceLine.getId())
                            .targetLineId(targetLine.getId())
                            .itemCode(sourceLine.getItemCode())
                            .reqQuantity(sourceLine.getReqQuantity() != null ? sourceLine.getReqQuantity().doubleValue() : 0.0)
                            .executedQuantity(sourceLine.getExecutedQuantity() != null ? sourceLine.getExecutedQuantity().doubleValue() : 0.0)
                            .unit(sourceLine.getUnit())
                            .warehouseCode(sourceLine.getWarehouseCode())
                            .locationCode(sourceLine.getLocationCode())
                            .lotCode(sourceLine.getLotCode())
                            .toWarehouseCode(targetLine.getWarehouseCode())
                            .toLocationCode(targetLine.getLocationCode())
                            .toLotCode(targetLine.getLotCode())
                            .build();
                    refDTOs.add(dto);
                } else if (!itemLines.isEmpty()) {
                    InvRequestLine singleLine = itemLines.get(0);
                    WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.builder()
                            .id(singleLine.getId())
                            .itemCode(singleLine.getItemCode())
                            .reqQuantity(singleLine.getReqQuantity() != null ? singleLine.getReqQuantity().doubleValue() : 0.0)
                            .executedQuantity(singleLine.getExecutedQuantity() != null ? singleLine.getExecutedQuantity().doubleValue() : 0.0)
                            .unit(singleLine.getUnit())
                            .warehouseCode(singleLine.getWarehouseCode())
                            .locationCode(singleLine.getLocationCode())
                            .lotCode(singleLine.getLotCode())
                            .build();
                    refDTOs.add(dto);
                }
            }
        } else {
            for (InvRequestLine line : lines) {
                WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.builder()
                        .id(line.getId())
                        .itemCode(line.getItemCode())
                        .reqQuantity(line.getReqQuantity() != null ? line.getReqQuantity().doubleValue() : 0.0)
                        .executedQuantity(line.getExecutedQuantity() != null ? line.getExecutedQuantity().doubleValue() : 0.0)
                        .unit(line.getUnit())
                        .warehouseCode(line.getWarehouseCode())
                        .locationCode(line.getLocationCode())
                        .lotCode(line.getLotCode())
                        .build();
                refDTOs.add(dto);
            }
        }

        return refDTOs;
    }
}
