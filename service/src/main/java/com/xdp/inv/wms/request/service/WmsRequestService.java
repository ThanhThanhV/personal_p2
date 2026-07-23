package com.xdp.inv.wms.request.service;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.custom.WmsRequestLineCustomRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.WmsConfigService;
import com.xdp.inv.service.WmsEnrichmentService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.wms.request.dto.*;
import com.xdp.inv.wms.request.dto.projection.WmsRequestHeaderProjection;
import com.xdp.inv.wms.request.handler.process_save.WmsRequestProcessSaveHandler;
import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.scm_inv.sdk.client.*;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsRequestService {

    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final WmsConfigService wmsConfigService;
    private final WmsEnrichmentService wmsEnrichmentService;
    private final SupportService supportService;

    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final WmsRequestLineCustomRepo requestLineCustomRepo;
    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;

    private final TenantManager tenantManager;
    private final WmsRequestTransitionService wmsRequestTransitionService;
    private final LotMasterRepo lotMasterRepo;

    private final ItemClient itemClient;
    private final SiteClient siteClient;
    private final WarehouseClient warehouseClient;
    private final WarehouseLocationClient warehouseLocationClient;
    private final CategoryClient categoryClient;

    private final List<WmsRequestProcessSaveHandler> processSaveHandlers;
    private final List<WmsRequestWorkflowHandler> workflowHandlers;

    private WmsRequestProcessSaveHandler getProcessSaveHandler(String type) {
        if (processSaveHandlers == null || type == null) return null;
        return processSaveHandlers.stream()
                .filter(h -> h.supports(type))
                .findFirst()
                .orElse(null);
    }

    private WmsRequestWorkflowHandler getWorkflowHandler(WmsRequestHeader header) {
        if (workflowHandlers == null || header == null) return null;
        return workflowHandlers.stream()
                .filter(h -> h.supports(header))
                .findFirst()
                .orElse(null);
    }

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

        String refType = ApplicationConstants.WmsRefType.PO.getCode();
        String reqType = ApplicationConstants.WmsRequestType.REQ_GR.getCode();
        if (Set.of(
                ApplicationConstants.TransactionType.GI_SO.getValue(),
                ApplicationConstants.TransactionType.SI.getValue()
        ).contains(headerDTO.getTransType())) {
            refType = ApplicationConstants.WmsRefType.SO.getCode();
            reqType = ApplicationConstants.WmsRequestType.REQ_GI.getCode();
        } else if (ApplicationConstants.TransactionType.TRN.name().equalsIgnoreCase(headerDTO.getTransaction())
                || (headerDTO.getTransType() != null && headerDTO.getTransType().toUpperCase().contains("TRN"))) {
            refType = ApplicationConstants.WmsRefType.TRANSFER.getCode();
            reqType = ApplicationConstants.WmsRequestType.REQ_TRN.getCode();
        } else if (ApplicationConstants.TransactionType.ADJ.name().equalsIgnoreCase(headerDTO.getTransaction())
                || (headerDTO.getTransType() != null && headerDTO.getTransType().toUpperCase().contains("ADJ"))) {
            refType = ApplicationConstants.WmsRefType.AUDIT.getCode();
            reqType = ApplicationConstants.WmsRequestType.REQ_ADJ.getCode();
        }

        // Check if request header already exists to ensure idempotency
        String requestCode = "REQ-" + refType + "-" + refCode;
        Optional<WmsRequestHeader> existingHeaderOpt = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), requestCode);
        if (existingHeaderOpt.isPresent()) {
            log.info("WMS Request Planning header {} already exists, skipping creation.", requestCode);
            return;
        }

        WmsRequestHeader requestHeader = WmsRequestHeader.of(context, requestCode, reqType);
        if (ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(reqType)) {
            requestHeader.setMode(ApplicationConstants.WmsRequestMode.PO.getCode());
        }
        requestHeaderRepo.save(requestHeader);

        List<WmsRequestLine> requestLines = new ArrayList<>();
        List<WmsRequestLineDTO> requestLineDTOs = new ArrayList<>();

        for (InvTransactionDTO tx : transactions) {
            WmsRequestLine line = WmsRequestLine.of(context, requestCode, tx);
            line.setRefType(refType);
            if (line.getRefHeaderCode() == null) {
                line.setRefHeaderCode(refCode);
            }
            requestLines.add(line);
        }

        // Enrich codes (resolving IDs to codes)
        wmsEnrichmentService.enrichRequestLinesFromDTOs(context, requestLines, transactions);

        Set<Long> itemIds = requestLines.stream().map(WmsRequestLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> warehouseIds = requestLines.stream().flatMap(l -> Stream.of(l.getWarehouseId(), l.getToWarehouseId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> locationIds = requestLines.stream().flatMap(l -> Stream.of(l.getLocationId(), l.getToLocationId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> lotIds = requestLines.stream().map(WmsRequestLine::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByID(context, itemIds);
        Map<Long, WarehouseDTO> warehouseMap = warehouseIds.isEmpty() ? Map.of() : warehouseClient.getMapByID(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationClient.getMapByID(context, locationIds);
        Map<Long, LotMaster> lotMap = lotIds.isEmpty() ? Map.of() : lotMasterRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds).stream().collect(Collectors.toMap(LotMaster::getId, Function.identity()));

        // Convert enriched entity lines back to DTOs for batch custom repository saving
        for (WmsRequestLine line : requestLines) {
            ItemDTO item = line.getItemId() != null ? itemMap.get(line.getItemId()) : null;
            WarehouseDTO wh = line.getWarehouseId() != null ? warehouseMap.get(line.getWarehouseId()) : null;
            WarehouseLocationDTO loc = line.getLocationId() != null ? locationMap.get(line.getLocationId()) : null;
            LotMaster lot = line.getLotId() != null ? lotMap.get(line.getLotId()) : null;

            WmsRequestLineDTO dto = WmsRequestLineDTO.builder()
                    .id(line.getId())
                    .headerId(requestHeader.getId())
                    .companyId(line.getCompanyId())
                    .requestCode(line.getRequestCode())
                    .itemCode(item != null ? item.getCode() : null)
                    .reqQuantity(line.getReqQuantity() != null ? line.getReqQuantity().doubleValue() : null)
                    .executedQuantity(line.getExecutedQuantity() != null ? line.getExecutedQuantity().doubleValue() : null)
                    .unit(line.getUnit())
                    .warehouseCode(wh != null ? wh.getCode() : null)
                    .locationCode(loc != null ? loc.getCode() : null)
                    .lotCode(lot != null ? lot.getCode() : null)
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
            connection = DataSourceUtils.getConnection(dataSource);
            requestLineCustomRepo.processSaveAll(connection, context, requestLineDTOs);
        } catch (TenantNotFoundException e) {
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
    public WmsRequestResponse createRequest(RequestContext context, WmsRequest request) {
        validateRequestPlanningEnabled(context);
        if (request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_blank_header);
        }
        WmsRequestHeaderDTO headerDTO = request.getHeader();
        List<WmsRequestLineDTO> lineDTOs = request.getLines();

        if (headerDTO == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_blank_header);
        }
        if (CollectionUtils.isEmpty(lineDTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_blank_lines);
        }
        if (ApplicationConstants.WmsRequestType.fromCode(headerDTO.getType()) == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_type,
                    headerDTO.getType());
        }
        normalizeInboundMode(headerDTO, lineDTOs);

        // Auto-generate code if blank
        String requestCode = headerDTO.getCode();
        if (StringUtils.isBlank(requestCode)) {
            requestCode = supportService.generateCode(
                    context,
                    ApplicationConstants.EntityType.wms_request_header,
                    null,
                    Map.of(ApplicationConstants.GenCodeType.TYPE.getValue(), headerDTO.getType())
            );
            headerDTO.setCode(requestCode);
        }

        String lockKey = RedisLockService.LockKeyBuilder.wmsRequestCode(context.getCompanyId(), headerDTO.getCode());
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> createRequestLocked(context, request)));
    }

    private WmsRequestResponse createRequestLocked(RequestContext context, WmsRequest request) {
        WmsRequestHeaderDTO headerDTO = request.getHeader();
        List<WmsRequestLineDTO> lineDTOs = request.getLines();

        // Check if code is already taken
        Optional<WmsRequestHeader> existingHeader = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), headerDTO.getCode());
        if (existingHeader.isPresent()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_exists_code, headerDTO.getCode());
        }

        boolean showError = !Boolean.FALSE.equals(request.getShowError());

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        // Dispatch to Process-Save Strategy Handler for validation and pre-processing ON DTOs
        WmsRequestProcessSaveHandler processSaveHandler = getProcessSaveHandler(headerDTO.getType());
        if (processSaveHandler != null) {
            Map<Long, List<InfoMessageDTO>> valMsgs = processSaveHandler.validate(context, headerDTO, lineDTOs, showError);
            if (ObjectUtils.isNotEmpty(valMsgs)) {
                infoMessages.putAll(valMsgs);
            }
            processSaveHandler.preProcess(context, headerDTO, lineDTOs);
        }

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return new WmsRequestResponse().buildInfoResponse(headerDTO, infoMessages);
        }

        WmsRequestHeader header = WmsRequestHeader.of(context, headerDTO);
        wmsEnrichmentService.enrichRequestHeader(context, header, headerDTO);

        WmsRequestHeader savedHeader = requestHeaderRepo.save(header);
        log.info("Created WMS Request Header: code={}, type={}", savedHeader.getCode(), savedHeader.getType());

        List<WmsRequestLine> lines = lineDTOs.stream()
                .map(dto -> {
                    WmsRequestLine line = WmsRequestLine.ofNew(context, savedHeader.getCode(), dto);
                    line.setHeaderId(savedHeader.getId());
                    return line;
                })
                .collect(Collectors.toList());

        wmsEnrichmentService.enrichRequestLinesFromLineDTOs(context, lines, lineDTOs);

        List<WmsRequestLine> savedLines = requestLineRepo.saveAll(lines);

        if (processSaveHandler != null) {
            processSaveHandler.postProcess(context, savedHeader, savedLines);
        }

        headerDTO.setId(savedHeader.getId());
        return new WmsRequestResponse().buildInfoResponse(headerDTO, infoMessages);
    }

    public WmsRequestResponse updateRequest(RequestContext context, Long id, WmsRequest request) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> updateRequestLocked(context, id, request)));
    }

    private WmsRequestResponse updateRequestLocked(RequestContext context, Long id, WmsRequest request) {
        validateRequestPlanningEnabled(context);
        if (request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_blank_header);
        }
        WmsRequestHeaderDTO headerDTO = request.getHeader();
        List<WmsRequestLineDTO> lineDTOs = request.getLines();
        Set<Long> deleteIds = request.getDeleteIds();

        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        // Only allow editing in NEW / PENDING state
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }

        if (headerDTO == null || ApplicationConstants.WmsRequestType.fromCode(headerDTO.getType()) == null) {
            throw new BusinessException(
                    headerDTO == null
                            ? ApplicationConstants.ValidationCode.wms_request_validate_not_blank_header
                            : ApplicationConstants.ValidationCode.wms_request_validate_invalid_type,
                    headerDTO != null ? headerDTO.getType() : null);
        }
        normalizeInboundMode(headerDTO, lineDTOs);

        boolean showError = !Boolean.FALSE.equals(request.getShowError());

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        // Dispatch to Process-Save Strategy Handler for validation and pre-processing ON DTOs
        WmsRequestProcessSaveHandler processSaveHandler = getProcessSaveHandler(headerDTO.getType());
        if (processSaveHandler != null) {
            Map<Long, List<InfoMessageDTO>> valMsgs = processSaveHandler.validate(context, headerDTO, lineDTOs, showError);
            if (ObjectUtils.isNotEmpty(valMsgs)) {
                infoMessages.putAll(valMsgs);
            }
            processSaveHandler.preProcess(context, headerDTO, lineDTOs);
        }

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return new WmsRequestResponse().buildInfoResponse(headerDTO, infoMessages);
        }

        // Update Header fields
        header.updateFromDTO(context, headerDTO);

        List<WmsRequestLine> existingLines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());

        // Delete ONLY explicitly requested line IDs in deleteIds
        if (!CollectionUtils.isEmpty(deleteIds) && !CollectionUtils.isEmpty(existingLines)) {
            List<WmsRequestLine> linesToDelete = existingLines.stream()
                    .filter(line -> deleteIds.contains(line.getId()))
                    .collect(Collectors.toList());
            if (!linesToDelete.isEmpty()) {
                requestLineRepo.deleteAll(linesToDelete);
                existingLines.removeAll(linesToDelete);
            }
        }

        Map<Long, WmsRequestLine> existingLineMap = CollectionUtils.isEmpty(existingLines) ? Map.of() : existingLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));

        List<WmsRequestLine> linesToSave = new ArrayList<>();
        if (!CollectionUtils.isEmpty(lineDTOs)) {
            for (WmsRequestLineDTO dto : lineDTOs) {
                if (dto.getId() != null && existingLineMap.containsKey(dto.getId())) {
                    WmsRequestLine existing = existingLineMap.get(dto.getId());
                    existing.updateFromDTO(context, dto);
                    linesToSave.add(existing);
                } else {
                    WmsRequestLine newLine = WmsRequestLine.ofNew(context, header.getCode(), dto);
                    newLine.setHeaderId(header.getId());
                    linesToSave.add(newLine);
                }
            }
        }

        wmsEnrichmentService.enrichRequestLinesFromLineDTOs(context, linesToSave, lineDTOs);

        WmsRequestHeader savedHeader = requestHeaderRepo.save(header);
        List<WmsRequestLine> savedLines = requestLineRepo.saveAll(linesToSave);

        if (processSaveHandler != null) {
            processSaveHandler.postProcess(context, savedHeader, savedLines);
        }

        headerDTO.setId(savedHeader.getId());
        return new WmsRequestResponse().buildInfoResponse(headerDTO, infoMessages);
    }

    public void deleteRequest(RequestContext context, Long id) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        redisLockService.execute(lockKey, () -> {
            transactionTemplate.executeWithoutResult(status -> deleteRequestLocked(context, id));
            return null;
        });
    }

    private void deleteRequestLocked(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        // Draft documents only (workflow status 5).
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (!CollectionUtils.isEmpty(lines)) {
            requestLineRepo.deleteAll(lines);
        }

        requestHeaderRepo.delete(header);
        log.info("Deleted WMS Planning Request: {}", header.getCode());
    }

    public WmsRequest getRequestDetail(RequestContext context, Long id, Boolean pendingOnly) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (Boolean.TRUE.equals(pendingOnly)) {
            lines = lines.stream()
                    .filter(line -> line.getExecutedQuantity() == null || line.getReqQuantity().compareTo(line.getExecutedQuantity()) > 0)
                    .collect(Collectors.toList());
        }
        return buildDetailDTO(context, header, lines);
    }

    public WmsRequestHeaderDTO getRequestHeader(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));
        return mapHeaderToDTO(context, header);
    }

    public List<WmsRequestLineDTO> getRequestLines(RequestContext context, Long id, Boolean pendingOnly) {
        return getRequestDetail(context, id, pendingOnly).getLines();
    }

    public WmsRequest getRequestDetailByCode(RequestContext context, String code, Boolean pendingOnly) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), code)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, code));

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (Boolean.TRUE.equals(pendingOnly)) {
            lines = lines.stream()
                    .filter(line -> line.getExecutedQuantity() == null || line.getReqQuantity().compareTo(line.getExecutedQuantity()) > 0)
                    .collect(Collectors.toList());
        }
        return buildDetailDTO(context, header, lines);
    }

    @Transactional(readOnly = true)
    public Page<WmsRequestHeaderDTO> searchRequests(RequestContext context, WmsRequestSearch search, Pageable pageable) {
        WmsRequestSearch reqSearch = search != null ? search : new WmsRequestSearch();
        Integer statusWork = reqSearch.getSafeStatusWork();

        Page<WmsRequestHeaderProjection> page;
        if (statusWork == -1) {
            page = requestHeaderRepo.searchAll(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTypes(), reqSearch.getResolvedModesSet(), reqSearch.getStatuses(),
                    pageable
            );
        } else {
            page = requestHeaderRepo.searchWithTask(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTypes(), reqSearch.getResolvedModesSet(), reqSearch.getStatuses(),
                    statusWork, pageable
            );
        }

        return page.map(WmsRequestHeaderProjection::toDTO);
    }

    public TaskCountResponse countTaskSummary(RequestContext context, String type) {
        Set<String> types = StringUtils.isNotEmpty(type) ? Set.of(type.trim()) : Set.of("#");
        return requestHeaderRepo.countTaskSummary(context.getCompanyId(), context.getRequester(), types);
    }

    @Transactional(readOnly = true)
    public List<WmsRequestHeaderDTO> exportRequests(RequestContext context, WmsRequestSearch search) {
        WmsRequestSearch reqSearch = search != null ? search : new WmsRequestSearch();
        Integer statusWork = reqSearch.getSafeStatusWork();

        List<WmsRequestHeaderProjection> projections;
        if (statusWork == -1) {
            projections = requestHeaderRepo.searchAll(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTypes(), reqSearch.getResolvedModesSet(), reqSearch.getStatuses()
            );
        } else {
            projections = requestHeaderRepo.searchWithTask(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTypes(), reqSearch.getResolvedModesSet(), reqSearch.getStatuses(),
                    statusWork
            );
        }

        if (CollectionUtils.isEmpty(projections)) {
            return Collections.emptyList();
        }

        return projections.stream().map(WmsRequestHeaderProjection::toDTO).collect(Collectors.toList());
    }

    // --- MAPPING HELPERS ---
    private WmsRequest buildDetailDTO(RequestContext context, WmsRequestHeader header, List<WmsRequestLine> lines) {
        WmsRequestHeaderDTO headerDTO = mapHeaderToDTO(context, header);
        if (CollectionUtils.isEmpty(lines)) {
            return WmsRequest.builder().header(headerDTO).lines(Collections.emptyList()).build();
        }

        Set<Long> itemIds = lines.stream().map(WmsRequestLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = lines.stream().flatMap(l -> Stream.of(l.getSiteId(), l.getToSiteId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> whIds = lines.stream().flatMap(l -> Stream.of(l.getWarehouseId(), l.getToWarehouseId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> locIds = lines.stream().flatMap(l -> Stream.of(l.getLocationId(), l.getToLocationId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> lotIds = lines.stream().map(WmsRequestLine::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemClient.getMapByID(context, itemIds);
        Map<Long, SiteDTO> siteMap = siteIds.isEmpty() ? Map.of() : siteClient.getMapByID(context, siteIds);
        Map<Long, WarehouseDTO> whMap = whIds.isEmpty() ? Map.of() : warehouseClient.getMapByID(context, whIds);
        Map<Long, WarehouseLocationDTO> locMap = locIds.isEmpty() ? Map.of() : warehouseLocationClient.getMapByID(context, locIds);
        Map<Long, LotMaster> lotMap = lotIds.isEmpty() ? Map.of() : lotMasterRepo.findAllByCompanyIdAndIdIn(header.getCompanyId(), lotIds).stream().collect(Collectors.toMap(LotMaster::getId, f -> f, (a, b) -> a));

        List<WmsRequestLineDTO> lineDTOs = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            WmsRequestLine line = lines.get(i);
            lineDTOs.add(mapLineToDTOWithBatchMaps(line, i + 1, itemMap, siteMap, whMap, locMap, lotMap));
        }

        return WmsRequest.builder()
                .header(headerDTO)
                .lines(lineDTOs)
                .build();
    }

    private WmsRequestHeaderDTO mapHeaderToDTO(RequestContext context, WmsRequestHeader entity) {
        String cateRequestCode = null;
        if (entity.getCateRequestId() != null) {
            CategoryDTO category = categoryClient.getById(RequestContext.of(entity.getCompanyId(), "system"), entity.getCateRequestId()).orElse(null);
            if (category != null) {
                cateRequestCode = category.getCode();
            }
        }
        return mapHeaderToDTO(entity, cateRequestCode);
    }

    private WmsRequestHeaderDTO mapHeaderToDTO(WmsRequestHeader entity, String cateRequestCode) {
        return entity.toDTO(cateRequestCode);
    }

    private WmsRequestLineDTO mapLineToDTOWithBatchMaps(
            WmsRequestLine entity,
            int lineNo,
            Map<Long, ItemDTO> itemMap,
            Map<Long, SiteDTO> siteMap,
            Map<Long, WarehouseDTO> whMap,
            Map<Long, WarehouseLocationDTO> locMap,
            Map<Long, LotMaster> lotMap
    ) {
        ItemDTO item = entity.getItemId() != null ? itemMap.get(entity.getItemId()) : null;
        SiteDTO site = entity.getSiteId() != null ? siteMap.get(entity.getSiteId()) : null;
        SiteDTO toSite = entity.getToSiteId() != null ? siteMap.get(entity.getToSiteId()) : null;
        WarehouseDTO wh = entity.getWarehouseId() != null ? whMap.get(entity.getWarehouseId()) : null;
        WarehouseLocationDTO loc = entity.getLocationId() != null ? locMap.get(entity.getLocationId()) : null;
        WarehouseDTO toWh = entity.getToWarehouseId() != null ? whMap.get(entity.getToWarehouseId()) : null;
        WarehouseLocationDTO toLoc = entity.getToLocationId() != null ? locMap.get(entity.getToLocationId()) : null;
        LotMaster lot = entity.getLotId() != null ? lotMap.get(entity.getLotId()) : null;

        return WmsRequestLineDTO.builder()
                .id(entity.getId())
                .companyId(entity.getCompanyId())
                .headerId(entity.getHeaderId())
                .requestCode(entity.getRequestCode())
                .headerCode(entity.getRequestCode())
                .lineNo(lineNo)
                .itemCode(item != null ? item.getCode() : null)
                .itemType(entity.getItemType())
                .reqQuantity(entity.getReqQuantity() != null ? entity.getReqQuantity().doubleValue() : null)
                .executedQuantity(entity.getExecutedQuantity() != null ? entity.getExecutedQuantity().doubleValue() : null)
                .unit(entity.getUnit())
                .secondaryUnit(entity.getSecondaryUnit())
                .secondaryQuantity(entity.getSecondaryQuantity() != null ? entity.getSecondaryQuantity().doubleValue() : null)
                .unitPrice(entity.getUnitPrice() != null ? entity.getUnitPrice().doubleValue() : null)
                .amount(entity.getAmount() != null ? entity.getAmount().doubleValue() : null)
                .siteCode(site != null ? site.getCode() : (wh != null && wh.getSiteId() != null && siteMap.containsKey(wh.getSiteId()) ? siteMap.get(wh.getSiteId()).getCode() : null))
                .toSiteCode(toSite != null ? toSite.getCode() : (toWh != null && toWh.getSiteId() != null && siteMap.containsKey(toWh.getSiteId()) ? siteMap.get(toWh.getSiteId()).getCode() : null))
                .warehouseCode(wh != null ? wh.getCode() : null)
                .locationCode(loc != null ? loc.getCode() : null)
                .toWarehouseCode(toWh != null ? toWh.getCode() : null)
                .toLocationCode(toLoc != null ? toLoc.getCode() : null)
                .lotCode(lot != null ? lot.getCode() : null)
                .refHeaderCode(entity.getRefHeaderCode())
                .refType(entity.getRefType())
                .refId(entity.getRefId())
                .description(entity.getDescription())
                .status(entity.getStatus())
                .createBy(entity.getCreateBy())
                .updateBy(entity.getUpdateBy())
                .createDate(entity.getCreateDate())
                .modifiedDate(entity.getModifiedDate())
                .version(entity.getVersion())
                .build();
    }

    public Map<Long, List<InfoMessageDTO>> updateRequestLinesOnly(RequestContext context, Long id, List<WmsRequestLineDTO> lineDTOs) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> updateRequestLinesOnlyLocked(context, id, lineDTOs)));
    }

    private Map<Long, List<InfoMessageDTO>> updateRequestLinesOnlyLocked(RequestContext context, Long id, List<WmsRequestLineDTO> lineDTOs) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        // Only allow editing in NEW / PENDING state
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        List<WmsRequestLine> existingLines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        Map<Long, WmsRequestLine> existingLineMap = CollectionUtils.isEmpty(existingLines) ? Map.of() : existingLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));

        List<WmsRequestLine> linesToSave = new ArrayList<>();
        if (!CollectionUtils.isEmpty(lineDTOs)) {
            for (WmsRequestLineDTO dto : lineDTOs) {
                if (dto.getId() != null && existingLineMap.containsKey(dto.getId())) {
                    WmsRequestLine existing = existingLineMap.get(dto.getId());
                    existing.updateFromDTO(context, dto);
                    linesToSave.add(existing);
                } else {
                    WmsRequestLine newLine = WmsRequestLine.ofNew(context, header.getCode(), dto);
                    newLine.setHeaderId(header.getId());
                    linesToSave.add(newLine);
                }
            }
        }

        wmsEnrichmentService.enrichRequestLinesFromLineDTOs(context, linesToSave, lineDTOs);

        // Dispatch to Process-Save Strategy Handler for validation and pre-processing ON DTOs
        WmsRequestProcessSaveHandler processSaveHandler = getProcessSaveHandler(header.getType());
        if (processSaveHandler != null) {
            WmsRequestHeaderDTO headerDTO = mapHeaderToDTO(context, header);
            Map<Long, List<InfoMessageDTO>> valMsgs = processSaveHandler.validate(context, headerDTO, lineDTOs, true);
            if (ObjectUtils.isNotEmpty(valMsgs)) {
                infoMessages.putAll(valMsgs);
            }
            processSaveHandler.preProcess(context, headerDTO, lineDTOs);
        }

        if (ObjectUtils.isNotEmpty(infoMessages)) {
            return infoMessages;
        }

        List<WmsRequestLine> savedLines = requestLineRepo.saveAll(linesToSave);

        if (processSaveHandler != null) {
            processSaveHandler.postProcess(context, header, savedLines);
        }

        return infoMessages;
    }

    private void validateRequestPlanningEnabled(RequestContext context) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableRequestPlanning()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_config_validate_not_equals_enable_request_planning);
        }
    }

    // --- WORKFLOW INTEGRATIONS ---
    public WmsRequestHeader startRequest(RequestContext context, Long id) {
        WmsRequestHeader snapshot = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));
        List<String> lockKeys = new ArrayList<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id));
        if (ApplicationConstants.WmsRequestType.REQ_GI.getCode().equalsIgnoreCase(snapshot.getType())) {
            requestLineRepo.findByCompanyIdAndHeaderId(context.getCompanyId(), id).stream()
                    .map(line -> RedisLockService.LockKeyBuilder.itemWarehouse(context.getCompanyId(),
                            line.getItemId(), line.getSiteId(), line.getWarehouseId(), line.getLocationId()))
                    .distinct().forEach(lockKeys::add);
        }
        return redisLockService.executeMultiLock(lockKeys,
                () -> transactionTemplate.execute(status -> startRequestLocked(context, id)), 2, 100L);
    }

    private WmsRequestHeader startRequestLocked(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }

        // 1. Invoke strategy handler for startRequest lifecycle (e.g. reserve PO ref_usage / allocations)
        WmsRequestWorkflowHandler workflowHandler = getWorkflowHandler(header);
        if (workflowHandler != null) {
            workflowHandler.onStartRequest(context, header);
        }

        // 2. Start the workflow engine process via the workflow handler
        boolean workflowStarted = false;
        try {
            if (workflowHandler != null) {
                workflowHandler.startWorkflow(context, header);
                workflowStarted = true;
            }

            header.setStatus(ApplicationConstants.STATUS_PENDING);
            header.setModifiedDate(Instant.now());
            return requestHeaderRepo.save(header);
        } catch (Exception e) {
            log.error("Failed to start request process for WMS Request: {}. Triggering resource rollback.", header.getCode(), e);

            // ROLLBACK: cancel workflow in engine if started
            if (workflowStarted) {
                try {
                    workflowHandler.cancelWorkflow(context, header);
                } catch (Exception ex) {
                    log.error("Failed to cancel workflow engine process during rollback for request {}: {}", header.getCode(), ex.getMessage(), ex);
                }
            }

            // ROLLBACK: release/cancel the reserved resources (e.g. release PO ref_usage / allocations)
            if (workflowHandler != null) {
                try {
                    workflowHandler.onReject(context, header);
                } catch (Exception ex) {
                    log.error("Failed to release resources during workflow rollback for request {}: {}", header.getCode(), ex.getMessage(), ex);
                }
            }
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_workflow_start, e.getMessage());
        }
    }

    @Transactional
    public WmsRequestHeader cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, rootId));

        Integer processStatus = Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED);
        Integer originalStatus = header.getStatus();

        // Run transition reject/cancel logic
        wmsRequestTransitionService.reject(context, header.getId());

        // Notify Workflow Service via the workflow handler to cancel active workflow if not in draft (NEW) state
        if (!Objects.equals(originalStatus, ApplicationConstants.STATUS_NEW)) {
            WmsRequestWorkflowHandler workflowHandler = getWorkflowHandler(header);
            if (workflowHandler != null) {
                workflowHandler.cancelWorkflow(context, header);
            }
        }

        header.setStatus(processStatus);
        header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        header.setModifiedDate(Instant.now());
        return requestHeaderRepo.save(header);
    }

    @Transactional
    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, rootId));

        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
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
        String cleanKeyword = StringUtils.isBlank(keyword) ? "#" : keyword.trim();
        String cleanType = StringUtils.isBlank(type) ? "#" : type.trim();

        Page<WmsRequestHeader> page = requestHeaderRepo.searchReferences(
                context.getCompanyId(), cleanKeyword, cleanType, ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.COMPLETED.getCode(), pageable);
        List<WmsRequestHeaderRefDTO> dtos = page.getContent().stream()
                .map(header -> WmsRequestHeaderRefDTO.builder()
                        .id(header.getId())
                        .code(header.getCode())
                        .type(header.getType())
                        .mode(header.getMode())
                        .status(header.getStatus())
                        .state(header.getState())
                        .build())
                .collect(Collectors.toList());
        return new PageImpl<>(dtos, pageable, page.getTotalElements());
    }

    public Page<WmsRequestHeaderRefDTO> searchAvailableInboundRequests(
            RequestContext context, WmsRequestSearch search, Pageable pageable) {
        WmsRequestSearch criteria = search != null ? search : new WmsRequestSearch();

        Page<WmsRequestHeader> page = requestHeaderRepo.searchAvailableInbound(
                context.getCompanyId(), criteria.getSafeKeyword(),
                ApplicationConstants.WmsRequestType.REQ_GR.getCode(), criteria.getResolvedModes(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(), pageable);
        Set<Long> headerIds = page.getContent().stream()
                .map(WmsRequestHeader::getId).collect(Collectors.toSet());
        Map<Long, List<WmsRequestLine>> linesByHeader = headerIds.isEmpty() ? Map.of()
                : requestLineRepo.findAllByCompanyIdAndHeaderIdIn(context.getCompanyId(), headerIds).stream()
                .filter(this::hasAvailableQuantity)
                .collect(Collectors.groupingBy(WmsRequestLine::getHeaderId));
        List<WmsRequestHeaderRefDTO> result = page.getContent().stream().map(header -> {
            List<WmsRequestLine> lines = linesByHeader.getOrDefault(header.getId(), List.of());
            BigDecimal available = lines.stream().map(this::getAvailableQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return WmsRequestHeaderRefDTO.builder()
                    .id(header.getId()).code(header.getCode()).type(header.getType())
                    .mode(header.getMode()).name(header.getDescription())
                    .status(header.getStatus()).state(header.getState())
                    .availableLineCount(lines.size()).availableQuantity(available.doubleValue())
                    .build();
        }).toList();
        return new PageImpl<>(result, pageable, page.getTotalElements());
    }

    public List<WmsRequestLineRefDTO> getAvailableInboundLines(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));
        if (!ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(header.getType())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_type, header.getType());
        }
        if (!ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())
                || ApplicationConstants.WmsRequestState.COMPLETED.getCode().equalsIgnoreCase(header.getState())
                || ApplicationConstants.WmsRequestState.CANCELLED.getCode().equalsIgnoreCase(header.getState())) {
            return List.of();
        }
        return getReferenceLines(context, header.getCode(), true);
    }

    public List<WmsRequestLineRefDTO> getReferenceLines(RequestContext context, String requestCode, Boolean pendingOnly) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), requestCode)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, requestCode));

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());

        if (Boolean.TRUE.equals(pendingOnly)) {
            lines = lines.stream()
                    .filter(line -> line.getExecutedQuantity() == null || line.getReqQuantity().compareTo(line.getExecutedQuantity()) > 0)
                    .toList();
        }

        Set<Long> refItemIds = lines.stream().map(WmsRequestLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> refWhIds = lines.stream().flatMap(l -> Stream.of(l.getWarehouseId(), l.getToWarehouseId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> refLocIds = lines.stream().flatMap(l -> Stream.of(l.getLocationId(), l.getToLocationId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> refLotIds = lines.stream().map(WmsRequestLine::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, ItemDTO> refItemMap = refItemIds.isEmpty() ? Map.of() : itemClient.getMapByID(context, refItemIds);
        Map<Long, WarehouseDTO> refWhMap = refWhIds.isEmpty() ? Map.of() : warehouseClient.getMapByID(context, refWhIds);
        Map<Long, WarehouseLocationDTO> refLocMap = refLocIds.isEmpty() ? Map.of() : warehouseLocationClient.getMapByID(context, refLocIds);
        Map<Long, LotMaster> refLotMap = refLotIds.isEmpty() ? Map.of() : lotMasterRepo.findAllByCompanyIdAndIdIn(header.getCompanyId(), refLotIds).stream().collect(Collectors.toMap(LotMaster::getId, Function.identity()));

        List<WmsRequestLineRefDTO> refDTOs = new ArrayList<>();

        if (ApplicationConstants.WmsRequestType.REQ_TRN.getCode().equalsIgnoreCase(header.getType())) {
            // For TRN: pair up lines on same itemId into a single DTO line
            Map<Long, List<WmsRequestLine>> groupedByItem = lines.stream()
                    .filter(l -> l.getItemId() != null)
                    .collect(Collectors.groupingBy(WmsRequestLine::getItemId));

            for (Map.Entry<Long, List<WmsRequestLine>> entry : groupedByItem.entrySet()) {
                List<WmsRequestLine> itemLines = entry.getValue();
                if (itemLines.size() >= 2) {
                    WmsRequestLine sourceLine = itemLines.get(0);
                    WmsRequestLine targetLine = itemLines.get(1);

                    ItemDTO item = refItemMap.get(sourceLine.getItemId());
                    WarehouseDTO srcWh = sourceLine.getWarehouseId() != null ? refWhMap.get(sourceLine.getWarehouseId()) : null;
                    WarehouseLocationDTO srcLoc = sourceLine.getLocationId() != null ? refLocMap.get(sourceLine.getLocationId()) : null;
                    LotMaster srcLot = sourceLine.getLotId() != null ? refLotMap.get(sourceLine.getLotId()) : null;

                    WarehouseDTO tgtWh = targetLine.getWarehouseId() != null ? refWhMap.get(targetLine.getWarehouseId()) : null;
                    WarehouseLocationDTO tgtLoc = targetLine.getLocationId() != null ? refLocMap.get(targetLine.getLocationId()) : null;
                    LotMaster tgtLot = targetLine.getLotId() != null ? refLotMap.get(targetLine.getLotId()) : null;

                    WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.builder()
                            .id(sourceLine.getId())
                            .targetLineId(targetLine.getId())
                            .itemCode(item != null ? item.getCode() : null)
                            .itemName(item != null ? item.getName() : null)
                            .reqQuantity(sourceLine.getReqQuantity() != null ? sourceLine.getReqQuantity().doubleValue() : 0.0)
                            .executedQuantity(sourceLine.getExecutedQuantity() != null ? sourceLine.getExecutedQuantity().doubleValue() : 0.0)
                            .availableQuantity(getAvailableQuantity(sourceLine).doubleValue())
                            .unit(sourceLine.getUnit())
                            .warehouseCode(srcWh != null ? srcWh.getCode() : null)
                            .locationCode(srcLoc != null ? srcLoc.getCode() : null)
                            .lotCode(srcLot != null ? srcLot.getCode() : null)
                            .toWarehouseCode(tgtWh != null ? tgtWh.getCode() : null)
                            .toLocationCode(tgtLoc != null ? tgtLoc.getCode() : null)
                            .toLotCode(tgtLot != null ? tgtLot.getCode() : null)
                            .build();
                    refDTOs.add(dto);
                } else if (!itemLines.isEmpty()) {
                    WmsRequestLine singleLine = itemLines.get(0);
                    ItemDTO item = refItemMap.get(singleLine.getItemId());
                    WarehouseDTO srcWh = singleLine.getWarehouseId() != null ? refWhMap.get(singleLine.getWarehouseId()) : null;
                    WarehouseLocationDTO srcLoc = singleLine.getLocationId() != null ? refLocMap.get(singleLine.getLocationId()) : null;
                    LotMaster srcLot = singleLine.getLotId() != null ? refLotMap.get(singleLine.getLotId()) : null;

                    WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.builder()
                            .id(singleLine.getId())
                            .itemCode(item != null ? item.getCode() : null)
                            .itemName(item != null ? item.getName() : null)
                            .reqQuantity(singleLine.getReqQuantity() != null ? singleLine.getReqQuantity().doubleValue() : 0.0)
                            .executedQuantity(singleLine.getExecutedQuantity() != null ? singleLine.getExecutedQuantity().doubleValue() : 0.0)
                            .availableQuantity(getAvailableQuantity(singleLine).doubleValue())
                            .unit(singleLine.getUnit())
                            .warehouseCode(srcWh != null ? srcWh.getCode() : null)
                            .locationCode(srcLoc != null ? srcLoc.getCode() : null)
                            .lotCode(srcLot != null ? srcLot.getCode() : null)
                            .build();
                    refDTOs.add(dto);
                }
            }
        } else {
            for (WmsRequestLine line : lines) {
                ItemDTO item = line.getItemId() != null ? refItemMap.get(line.getItemId()) : null;
                WarehouseDTO wh = line.getWarehouseId() != null ? refWhMap.get(line.getWarehouseId()) : null;
                WarehouseLocationDTO loc = line.getLocationId() != null ? refLocMap.get(line.getLocationId()) : null;
                LotMaster lot = line.getLotId() != null ? refLotMap.get(line.getLotId()) : null;

                WmsRequestLineRefDTO dto = WmsRequestLineRefDTO.builder()
                        .id(line.getId())
                        .itemCode(item != null ? item.getCode() : null)
                        .itemName(item != null ? item.getName() : null)
                        .reqQuantity(line.getReqQuantity() != null ? line.getReqQuantity().doubleValue() : 0.0)
                        .executedQuantity(line.getExecutedQuantity() != null ? line.getExecutedQuantity().doubleValue() : 0.0)
                        .availableQuantity(getAvailableQuantity(line).doubleValue())
                        .unit(line.getUnit())
                        .warehouseCode(wh != null ? wh.getCode() : null)
                        .locationCode(loc != null ? loc.getCode() : null)
                        .lotCode(lot != null ? lot.getCode() : null)
                        .build();
                refDTOs.add(dto);
            }
        }

        return refDTOs;
    }

    private void normalizeInboundMode(WmsRequestHeaderDTO header, List<WmsRequestLineDTO> lines) {
        if (header == null || !ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(header.getType())) {
            if (header != null) header.setMode(null);
            return;
        }
        boolean hasPoReference = !CollectionUtils.isEmpty(lines) && lines.stream()
                .anyMatch(line -> line != null
                        && ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(line.getRefType()));
        ApplicationConstants.WmsRequestMode mode = ApplicationConstants.WmsRequestMode.fromCode(header.getMode());
        if (mode == null
                || (mode == ApplicationConstants.WmsRequestMode.DIRECT && hasPoReference)
                || (mode == ApplicationConstants.WmsRequestMode.PO && !hasPoReference)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_mode, header.getMode());
        }
        header.setMode(mode.getCode());
    }

    private boolean hasAvailableQuantity(WmsRequestLine line) {
        return getAvailableQuantity(line).compareTo(BigDecimal.ZERO) > 0;
    }

    private BigDecimal getAvailableQuantity(WmsRequestLine line) {
        BigDecimal required = line != null && line.getReqQuantity() != null
                ? line.getReqQuantity() : BigDecimal.ZERO;
        BigDecimal executed = line != null && line.getExecutedQuantity() != null
                ? line.getExecutedQuantity() : BigDecimal.ZERO;
        return required.subtract(executed).max(BigDecimal.ZERO);
    }

    private String normalizeModeFilter(String mode) {
        if (StringUtils.isBlank(mode) || "#".equals(mode.trim())) {
            return "#";
        }
        ApplicationConstants.WmsRequestMode parsed =
                ApplicationConstants.WmsRequestMode.fromCode(mode);
        return parsed != null ? parsed.getCode() : mode.trim();
    }
}
