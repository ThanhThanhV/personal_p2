package com.xdp.inv.wms.request.service;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.wms.operation.service.WmsPickingAvailabilityService;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.custom.WmsRequestLineCustomRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.wms.request.dto.*;
import com.xdp.inv.wms.request.dto.projection.WmsRequestHeaderProjection;
import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import com.xdp.inv.wms.request.handler.process_save.WmsRequestProcessSaveHandler;
import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.mapper.WmsPickingReferenceMapper;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.scm_inv.sdk.client.*;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.service.WmsTaskService;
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
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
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
    private final WmsGiExecutionPolicyService giExecutionPolicyService;
    private final SupportService supportService;

    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final WmsRequestLineCustomRepo requestLineCustomRepo;
    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final WmsPickingAvailabilityService pickingAvailabilityService;
    private final WmsPickingExecutionRepo pickingExecutionRepo;
    private final WmsPickingIssueLinkRepo pickingIssueLinkRepo;
    private final WmsPickingReferenceMapper pickingReferenceMapper;

    private final TenantManager tenantManager;
    private final WmsRequestTransitionService wmsRequestTransitionService;
    private final LotMasterRepo lotMasterRepo;
    private final ItemWarehouseAllocationRepo allocationRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;

    private final WmsTransferRequestExecutionService transferExecutionService;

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

        boolean goodsIssue = ApplicationConstants.TransactionType.GI.getValue()
                .equalsIgnoreCase(headerDTO.getTransaction());

        /*
         * syncAuto của GI là kết quả xuất kho đã được handler sync_calculation ghi sổ.
         * Không tạo REQ-GI sau khi tồn đã giảm vì sẽ sinh kế hoạch mồ côi và giữ hàng lần nữa.
         */
        if (goodsIssue && Boolean.TRUE.equals(headerDTO.getSyncAuto())) {
            log.info(
                    "Skip WMS request planning for posted GI {}, transType={}",
                    headerDTO.getCode(),
                    headerDTO.getTransType()
            );
            return;
        }

        /*
         * Chỉ lập REQ-GI tự động khi bên gửi giao việc thực thi cho WMS nội bộ.
         * GI tích hợp DIRECT/EXTERNAL_WMS không được sinh request và reservation mồ côi.
         */
        WmsGiExecutionPolicyService.ExecutionMode executionMode = goodsIssue
                ? giExecutionPolicyService.resolve(headerDTO)
                : null;

        if (goodsIssue
                && executionMode != WmsGiExecutionPolicyService.ExecutionMode.LOCAL_WMS) {
            log.info(
                    "Skip local WMS planning for GI {}, executionMode={}",
                    headerDTO.getCode(),
                    executionMode
            );
            return;
        }

        String refCode = headerDTO.getRefCode();
        if (refCode == null) {
            log.warn("WMS Planning Request requires refCode from incoming sync header.");
            return;
        }

        String refType = ApplicationConstants.WmsRefType.PO.getCode();
        String reqType = ApplicationConstants.WmsRequestType.REQ_GR.getCode();
        if (Set.of(
                ApplicationConstants.TransactionType.GI_SO.getValue(),
                ApplicationConstants.TransactionType.SI.getValue(),
                ApplicationConstants.TransactionType.GI_RET.getValue()
        ).contains(headerDTO.getTransType())) {
            refType = ApplicationConstants.TransactionType.GI_RET.getValue()
                    .equals(headerDTO.getTransType())
                    ? ApplicationConstants.WmsRefType.PO.getCode()
                    : ApplicationConstants.WmsRefType.SO.getCode();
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
        Map<Long, LotMaster> lotMap = getLotMap(context.getCompanyId(), lotIds);

        // Convert enriched entity lines back to DTOs for batch custom repository saving
        for (WmsRequestLine line : requestLines) {
            ItemDTO item = line.getItemId() != null ? itemMap.get(line.getItemId()) : null;
            WarehouseDTO wh = line.getWarehouseId() != null ? warehouseMap.get(line.getWarehouseId()) : null;
            WarehouseLocationDTO loc = line.getLocationId() != null ? locationMap.get(line.getLocationId()) : null;
            LotMaster lot = line.getLotId() != null ? lotMap.get(line.getLotId()) : null;

            WmsRequestLineDTO dto = WmsRequestLineDTO.forBatchSave(
                    line,
                    requestHeader.getId(),
                    item,
                    wh,
                    loc,
                    lot
            );
            requestLineDTOs.add(dto);
        }

        // Save batch using Connection
        Connection connection = null;
        try {
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            DataSource dataSource = tenantManager.getCurrentDataSource();
            connection = DataSourceUtils.getConnection(dataSource);
            requestLineCustomRepo.processSaveAll(connection, context, requestLines);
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
        Instant configEffectiveAt = header.getExpectedDate() != null
                ? header.getExpectedDate()
                : (context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        Map<String, Object> configData = wmsConfigService.snapshot(
                context,
                header.getWmsConfigData(),
                configEffectiveAt
        );
        header.setWmsConfigData(configData);
        header.setWmsConfigVersion(Objects.toString(
                configData.get(WmsConfigService.SNAPSHOT_VERSION_KEY),
                null
        ));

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

        // Chỉ cho phép sửa bản nháp. PENDING đã tạo workflow và ghi nhận tham chiếu nguồn.
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }

        Instant configEffectiveAt = header.getExpectedDate() != null
                ? header.getExpectedDate()
                : (context.getRequestTime() != null ? context.getRequestTime() : Instant.now());
        Map<String, Object> configData = wmsConfigService.snapshot(
                context,
                header.getWmsConfigData(),
                configEffectiveAt
        );
        header.setWmsConfigData(configData);
        header.setWmsConfigVersion(Objects.toString(
                configData.get(WmsConfigService.SNAPSHOT_VERSION_KEY),
                null
        ));

        if (headerDTO == null || ApplicationConstants.WmsRequestType.fromCode(headerDTO.getType()) == null) {
            throw new BusinessException(
                    headerDTO == null
                            ? ApplicationConstants.ValidationCode.wms_request_validate_not_blank_header
                            : ApplicationConstants.ValidationCode.wms_request_validate_invalid_type,
                    headerDTO != null ? headerDTO.getType() : null);
        }
        if (!header.getType().equalsIgnoreCase(headerDTO.getType())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_type,
                    headerDTO.getType());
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

    @Transactional(readOnly = true)
    public WmsRequest getRequestDetail(RequestContext context, Long id, Boolean pendingOnly) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(
                context.getCompanyId(), header.getCode());
        if (Boolean.TRUE.equals(pendingOnly)) {
            lines = lines.stream()
                    .filter(line -> line.getExecutedQuantity() == null
                            || line.getReqQuantity().compareTo(line.getExecutedQuantity()) > 0)
                    .collect(Collectors.toList());
        }
        return buildDetailDTO(context, header, lines);
    }

    @Transactional(readOnly = true)
    public WmsRequestHeaderDTO getRequestHeader(RequestContext context, Long id) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));
        return mapHeaderToDTO(context, header);
    }

    @Transactional(readOnly = true)
    public List<WmsRequestLineDTO> getRequestLines(RequestContext context, Long id, Boolean pendingOnly) {
        return getRequestDetail(context, id, pendingOnly).getLines();
    }

    @Transactional(readOnly = true)
    public WmsRequest getRequestDetailByCode(RequestContext context, String code, Boolean pendingOnly) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), code)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, code));

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(
                context.getCompanyId(), header.getCode());
        if (Boolean.TRUE.equals(pendingOnly)) {
            lines = lines.stream()
                    .filter(line -> line.getExecutedQuantity() == null
                            || line.getReqQuantity().compareTo(line.getExecutedQuantity()) > 0)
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
                    reqSearch.getFromDate(), reqSearch.getToDate(), pageable
            );
        } else {
            page = requestHeaderRepo.searchWithTask(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTypes(), reqSearch.getResolvedModesSet(), reqSearch.getStatuses(),
                    statusWork, reqSearch.getFromDate(), reqSearch.getToDate(), pageable
            );
        }

        return page.map(WmsRequestHeaderProjection::toDTO);
    }

    @Transactional(readOnly = true)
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
            return WmsRequest.of(headerDTO, Collections.emptyList());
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
        Map<Long, LotMaster> lotMap = getLotMap(header.getCompanyId(), lotIds);

        List<WmsRequestLineDTO> lineDTOs = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            WmsRequestLine line = lines.get(i);
            lineDTOs.add(mapLineToDTOWithBatchMaps(line, i + 1, itemMap, siteMap, whMap, locMap, lotMap));
        }

        return WmsRequest.of(headerDTO, lineDTOs);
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

        String siteCode = site != null
                ? site.getCode()
                : wh != null && wh.getSiteId() != null && siteMap.containsKey(wh.getSiteId())
                ? siteMap.get(wh.getSiteId()).getCode()
                : null;
        String toSiteCode = toSite != null
                ? toSite.getCode()
                : toWh != null && toWh.getSiteId() != null && siteMap.containsKey(toWh.getSiteId())
                ? siteMap.get(toWh.getSiteId()).getCode()
                : null;

        return WmsRequestLineDTO.detailed(
                entity,
                lineNo,
                item,
                siteCode,
                wh,
                loc,
                toSiteCode,
                toWh,
                toLoc,
                lot
        );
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

    public Map<Long, List<InfoMessageDTO>> updateRequestLinesOnly(RequestContext context, Long id, List<WmsRequestLineDTO> lineDTOs) {
        String lockKey = RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id);
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> updateRequestLinesOnlyLocked(context, id, lineDTOs)));
    }

    private Map<Long, List<InfoMessageDTO>> updateRequestLinesOnlyLocked(RequestContext context, Long id, List<WmsRequestLineDTO> lineDTOs) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, id));

        // Không sửa dòng sau khi yêu cầu đã bắt đầu workflow.
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus())) {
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
            normalizeInboundMode(headerDTO, lineDTOs);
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
        boolean reservesStock = ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(snapshot.getType())
                || ApplicationConstants.WmsRequestType.REQ_TRN.getCode()
                .equalsIgnoreCase(snapshot.getType());
        if (reservesStock) {
            TransactionTemplate readOnlyTransaction = new TransactionTemplate(
                    Objects.requireNonNull(transactionTemplate.getTransactionManager())
            );
            readOnlyTransaction.setReadOnly(true);

            // Transaction đọc chỉ tồn tại trong lúc consume JPA Stream. Connection được
            // đóng trước khi chờ Redis lock, còn dữ liệu không phải materialize thành List.
            readOnlyTransaction.executeWithoutResult(status -> {
                try (Stream<WmsRequestLine> stream = requestLineRepo
                        .streamAllByCompanyIdAndHeaderId(context.getCompanyId(), id)) {
                    stream.forEach(line -> {
                        lockKeys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                                context.getCompanyId(),
                                line.getItemId(),
                                line.getSiteId(),
                                line.getWarehouseId(),
                                line.getLocationId()
                        ));

                        if (ApplicationConstants.WmsRequestType.REQ_TRN.getCode()
                                .equalsIgnoreCase(snapshot.getType())) {
                            lockKeys.add(RedisLockService.LockKeyBuilder.wmsSourceLine(
                                    context.getCompanyId(),
                                    ApplicationConstants.WmsRequestType.REQ_TRN.getCode(),
                                    line.getId()
                            ));

                            if (line.getLotId() != null) {
                                lockKeys.add(RedisLockService.LockKeyBuilder.lot(
                                        context.getCompanyId(),
                                        line.getLotId()
                                ));
                            }
                        }
                    });
                }
            });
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
        Long rootId = Optional.ofNullable(request)
                .map(WorkflowRequest::getRootId)
                .orElse(0L);
        getLogSyncDataService().logProcessVoid(
                context,
                String.valueOf(rootId),
                "WmsRequestService.finishRequest() ---> Status: " + status,
                "WMS_REQUEST",
                () -> finishRequestLogged(context, status, rootId),
                true
        );
    }

    private void finishRequestLogged(
            RequestContext context,
            Integer status,
            Long rootId
    ) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, rootId));

        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }

        if (status.equals(ApplicationConstants.STATUS_APPROVED)) {
            WmsRequestHeader approved = wmsRequestTransitionService.approve(
                    context, header.getId());
            scheduleAutomaticPicking(context, approved);
        } else if (status.equals(ApplicationConstants.STATUS_REJECTED)) {
            wmsRequestTransitionService.reject(context, header.getId());
        } else {
            header.setStatus(status);
            header.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
            header.setModifiedDate(Instant.now());
            requestHeaderRepo.save(header);
        }
    }

    private void scheduleAutomaticPicking(
            RequestContext context,
            WmsRequestHeader approved
    ) {
        if (!ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(approved.getType())) {
            return;
        }
        TenantWmsConfig config = wmsConfigService.getWmsConfig(
                context,
                approved.getWmsConfigData(),
                approved.getCreateDate()
        );
        boolean autoCreate = config != null
                && ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode()
                .equals(config.getPickingCreationMode());
        if (!autoCreate) {
            return;
        }

        Runnable action = () -> {
            try {
                StaticContextAccessor.getBean(WmsTaskService.class)
                        .generatePickingTaskFromRequest(context, approved.getCode());
                log.info("Auto-created Picking task from approved REQ-GI {}", approved.getCode());
            } catch (RuntimeException exception) {
                log.error("Cannot auto-create Picking task from approved REQ-GI {}",
                        approved.getCode(), exception);
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        action.run();
                    }
                }
        );
    }

    private LogSyncDataService getLogSyncDataService() {
        return StaticContextAccessor.getBean(LogSyncDataService.class);
    }

    @Transactional(readOnly = true)
    public Page<WmsRequestHeaderRefDTO> searchAvailableInboundRequests(
            RequestContext context, WmsRequestSearch search, Pageable pageable) {
        WmsRequestSearch criteria = search != null ? search : new WmsRequestSearch();

        Page<WmsRequestHeader> page = requestHeaderRepo.searchAvailableInbound(
                context.getCompanyId(), criteria.getSafeKeyword(),
                ApplicationConstants.WmsRequestType.REQ_GR.getCode(), criteria.getResolvedModes(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(),
                ApplicationConstants.EPSILON,
                pageable);
        Set<Long> headerIds = page.getContent().stream()
                .map(WmsRequestHeader::getId).collect(Collectors.toSet());
        List<WmsRequestLine> requestLines = headerIds.isEmpty()
                ? List.of()
                : requestLineRepo.findAllByCompanyIdAndHeaderIdIn(
                        context.getCompanyId(),
                        headerIds
                );

        Map<Long, BigDecimal> activeGrQuantityByRequestLine = loadActiveGrQuantityByRequestLine(
                context,
                requestLines
        );

        Map<Long, List<WmsRequestLine>> linesByHeader = requestLines.stream()
                .filter(line -> getAvailableInboundQuantity(
                        line,
                        activeGrQuantityByRequestLine
                ).compareTo(ApplicationConstants.EPSILON) > 0)
                .collect(Collectors.groupingBy(WmsRequestLine::getHeaderId));

        List<WmsRequestHeaderRefDTO> result = page.getContent().stream().map(header -> {
            List<WmsRequestLine> lines = linesByHeader.getOrDefault(header.getId(), List.of());
            BigDecimal available = lines.stream()
                    .map(line -> getAvailableInboundQuantity(
                            line,
                            activeGrQuantityByRequestLine
                    ))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return WmsRequestHeaderRefDTO.inbound(
                    header,
                    lines.size(),
                    available.doubleValue()
            );
        }).toList();
        return new PageImpl<>(result, pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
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
        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(),
                id
        );

        Map<Long, BigDecimal> activeGrQuantityByRequestLine = loadActiveGrQuantityByRequestLine(
                context,
                lines
        );

        Map<Long, WmsRequestLineRefDTO> dtoByLine = getJoinedReferenceLines(
                context,
                header.getCode(),
                false
        ).stream().collect(Collectors.toMap(
                WmsRequestLineRefDTO::getId,
                Function.identity()
        ));

        return lines.stream()
                .map(line -> {
                    BigDecimal available = getAvailableInboundQuantity(
                            line,
                            activeGrQuantityByRequestLine
                    );

                    WmsRequestLineRefDTO dto = dtoByLine.get(line.getId());

                    if (dto != null) {
                        dto.setAvailableQuantity(available.doubleValue());
                    }

                    return dto;
                })
                .filter(Objects::nonNull)
                .filter(dto -> dto.getAvailableQuantity() > ApplicationConstants.EPSILON.doubleValue())
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<WmsRequestHeaderRefDTO> searchAvailableOutboundRequests(
            RequestContext context,
            WmsRequestSearch search,
            Pageable pageable
    ) {
        WmsRequestSearch criteria = search != null ? search : new WmsRequestSearch();
        Set<String> executionStates = Set.of(
                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
        );
        Page<WmsTask> page = taskRepo.searchAvailableOutboundPickingTasks(
                context.getCompanyId(),
                criteria.getSafeKeyword(),
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                Set.of(ApplicationConstants.STATUS_REJECTED,
                        ApplicationConstants.STATUS_CANCELLED),
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                executionStates,
                pageable
        );
        Set<Long> taskIds = page.getContent().stream()
                .map(WmsTask::getId)
                .collect(Collectors.toSet());
        if (taskIds.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, page.getTotalElements());
        }

        List<WmsPickingExecution> executions;
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndTaskIdInAndStateIn(
                        context.getCompanyId(), taskIds, executionStates)) {
            executions = stream
                    .filter(execution -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE, execution.getStatus()))
                    .toList();
        }
        Set<Long> executionIds = executions.stream()
                .map(WmsPickingExecution::getId)
                .collect(Collectors.toSet());
        Map<Long, BigDecimal> issuedByExecution = loadIssuedByPickingExecution(
                context, executionIds);
        Map<Long, List<WmsPickingExecution>> executionsByTask = executions.stream()
                .collect(Collectors.groupingBy(WmsPickingExecution::getTaskId));

        Set<Long> requestHeaderIds = executions.stream()
                .map(WmsPickingExecution::getRequestHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestHeader> requestById = requestHeaderRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), requestHeaderIds)
                .stream()
                .collect(Collectors.toMap(WmsRequestHeader::getId, Function.identity()));

        List<WmsRequestHeaderRefDTO> content = page.getContent().stream()
                .map(task -> {
                    List<WmsPickingExecution> taskExecutions = executionsByTask
                            .getOrDefault(task.getId(), List.of());
                    BigDecimal picked = taskExecutions.stream()
                            .map(WmsPickingExecution::getQuantity)
                            .map(this::safeQuantity)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal claimed = taskExecutions.stream()
                            .map(execution -> issuedByExecution.getOrDefault(
                                    execution.getId(), BigDecimal.ZERO))
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal available = taskExecutions.stream()
                            .map(execution -> safeQuantity(execution.getQuantity())
                                    .subtract(issuedByExecution.getOrDefault(
                                            execution.getId(), BigDecimal.ZERO))
                                    .max(BigDecimal.ZERO))
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    int availableLines = (int) taskExecutions.stream()
                            .filter(execution -> safeQuantity(execution.getQuantity())
                                    .subtract(issuedByExecution.getOrDefault(
                                            execution.getId(), BigDecimal.ZERO))
                                    .compareTo(ApplicationConstants.EPSILON) > 0)
                            .count();
                    WmsRequestHeader request = taskExecutions.stream()
                            .map(WmsPickingExecution::getRequestHeaderId)
                            .filter(Objects::nonNull)
                            .map(requestById::get)
                            .filter(Objects::nonNull)
                            .findFirst()
                            .orElse(null);
                    return WmsRequestHeaderRefDTO.outboundPicking(
                            task, request, availableLines,
                            picked.doubleValue(), claimed.doubleValue(),
                            available.doubleValue());
                })
                .toList();
        return new PageImpl<>(content, pageable, page.getTotalElements());
    }

    private Map<Long, BigDecimal> loadIssuedByPickingExecution(
            RequestContext context,
            Set<Long> executionIds
    ) {
        if (executionIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<WmsPickingIssueLink> stream = pickingIssueLinkRepo
                .streamAllByCompanyIdAndPickingExecutionIdIn(
                        context.getCompanyId(), executionIds)) {
            return stream
                    .filter(link -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE, link.getStatus()))
                    .collect(Collectors.groupingBy(
                            WmsPickingIssueLink::getPickingExecutionId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    link -> safeQuantity(link.getQuantity()),
                                    BigDecimal::add
                            )
                    ));
        }
    }

    /**
     * Danh sách REQ-GI còn lượng giữ chưa được kéo hết vào Picking.
     */
    @Transactional(readOnly = true)
    public Page<WmsRequestHeaderRefDTO> searchAvailablePickingRequests(
            RequestContext context,
            WmsRequestSearch search,
            Pageable pageable
    ) {
        WmsRequestSearch criteria = search != null ? search : new WmsRequestSearch();
        Set<String> activeAllocationStates = Set.of(
                ApplicationConstants.AllocationState.HOLD.name(),
                ApplicationConstants.AllocationState.CONFIRMED.name()
        );

        Page<WmsRequestHeader> page = requestHeaderRepo.searchAvailableForPicking(
                context.getCompanyId(),
                criteria.getSafeKeyword(),
                ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(),
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                activeAllocationStates,
                ApplicationConstants.EPSILON,
                pageable
        );

        Set<Long> headerIds = page.getContent().stream()
                .map(WmsRequestHeader::getId)
                .collect(Collectors.toSet());
        List<WmsRequestLine> lines = headerIds.isEmpty()
                ? List.of()
                : requestLineRepo.findAllByCompanyIdAndHeaderIdIn(
                        context.getCompanyId(),
                        headerIds
                );
        Map<Long, List<WmsRequestLine>> linesByHeader = lines.stream()
                .collect(Collectors.groupingBy(WmsRequestLine::getHeaderId));
        Map<Long, OutboundLineQuantity> quantityByLine = buildOutboundQuantityByLine(
                context,
                lines
        );

        List<WmsRequestHeaderRefDTO> content = page.getContent().stream()
                .map(header -> summarizePickingRequest(
                        header,
                        linesByHeader.getOrDefault(header.getId(), List.of()),
                        quantityByLine
                ))
                .filter(dto -> dto.getRemainingToPlan() != null
                        && dto.getRemainingToPlan()
                        > ApplicationConstants.EPSILON.doubleValue())
                .toList();

        return new PageImpl<>(content, pageable, page.getTotalElements());
    }

    /**
     * Các dòng REQ-GI còn được kéo vào Picking. Kết quả luôn trả cả lượng đã kéo
     * và lượng còn lại để FE không tự suy diễn từ số lượng yêu cầu.
     */
    @Transactional(readOnly = true)
    public List<WmsRequestLineRefDTO> getAvailablePickingRequestLines(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requireAvailableOutboundHeader(context, requestId);
        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(),
                requestId
        );
        Map<Long, OutboundLineQuantity> quantityByLine = buildOutboundQuantityByLine(
                context,
                lines
        );
        Map<Long, WmsRequestLineRefDTO> dtoByLine = getJoinedReferenceLines(
                context,
                header.getCode(),
                false
        ).stream().collect(Collectors.toMap(
                WmsRequestLineRefDTO::getId,
                Function.identity()
        ));

        List<WmsRequestLineRefDTO> result = lines.stream()
                .map(line -> applyPickingAvailability(
                        dtoByLine.get(line.getId()),
                        quantityByLine.getOrDefault(line.getId(), OutboundLineQuantity.empty())
                ))
                .filter(Objects::nonNull)
                .filter(dto -> dto.getRemainingToPlan()
                        > ApplicationConstants.EPSILON.doubleValue())
                .toList();

        pickingAvailabilityService.applyLocationOptions(context, result);
        return result;
    }

    /**
     * Trả trực tiếp từng dòng có thể thao tác trên Web/Mobile. Một dòng REQ-GI cấp kho
     * được bung thành nhiều dòng theo location + lot của item_location, nhưng mọi dòng
     * vẫn giữ requestLineId và các allocation của yêu cầu nguồn.
     */
    @Transactional(readOnly = true)
    public List<WmsPickingReferenceLineDTO> getAvailablePickingLocationLines(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requireAvailableOutboundHeader(context, requestId);
        return pickingReferenceMapper.expand(
                header,
                getAvailablePickingRequestLines(context, requestId)
        );
    }

    @Transactional(readOnly = true)
    public List<WmsRequestLineRefDTO> getAvailableOutboundLines(
            RequestContext context,
            Long pickingTaskId
    ) {
        WmsTask task = taskRepo.findByCompanyIdAndId(
                        context.getCompanyId(), pickingTaskId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id,
                        pickingTaskId));
        if (!ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(task.getTaskType())
                || ApplicationConstants.WmsTaskState.CANCELLED.getCode()
                .equals(task.getState())
                || Set.of(ApplicationConstants.STATUS_REJECTED,
                        ApplicationConstants.STATUS_CANCELLED).contains(task.getStatus())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    task.getCode(), task.getStatus());
        }

        List<WmsPickingExecution> executions;
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndTaskIdInAndStateIn(
                        context.getCompanyId(),
                        Set.of(pickingTaskId),
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
                        ))) {
            executions = stream
                    .filter(execution -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE, execution.getStatus()))
                    .toList();
        }
        if (executions.isEmpty()) {
            return List.of();
        }

        Set<Long> requestHeaderIds = executions.stream()
                .map(WmsPickingExecution::getRequestHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (requestHeaderIds.size() != 1) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    "OUTBOUND_PICKING_REQUIRES_SINGLE_REQ_GI");
        }
        WmsRequestHeader header = requireAvailableOutboundHeader(
                context, requestHeaderIds.iterator().next());
        Set<Long> requestLineIds = executions.stream()
                .map(WmsPickingExecution::getRequestLineId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestLineRefDTO> requestDtoByLine = getJoinedReferenceLines(
                context, header.getCode(), false).stream()
                .filter(dto -> requestLineIds.contains(dto.getId()))
                .collect(Collectors.toMap(
                        WmsRequestLineRefDTO::getId,
                        Function.identity()
                ));

        Set<Long> executionIds = executions.stream()
                .map(WmsPickingExecution::getId)
                .collect(Collectors.toSet());
        Map<Long, BigDecimal> issuedByExecution = loadIssuedByPickingExecution(
                context, executionIds);

        Set<Long> taskLineIds = executions.stream()
                .map(WmsPickingExecution::getTaskLineId)
                .collect(Collectors.toSet());
        Map<Long, WmsTaskLine> taskLineById = taskLineRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), taskLineIds)
                .stream()
                .collect(Collectors.toMap(WmsTaskLine::getId, Function.identity()));

        Set<Long> locationIds = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getSourceLocationId(),
                        execution.getTargetLocationId(),
                        execution.getInventoryLocationId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WarehouseLocationDTO> locationById = locationIds.isEmpty()
                ? Map.of()
                : warehouseLocationClient.getMapByID(context, locationIds);

        Set<Long> lotIds = executions.stream()
                .map(WmsPickingExecution::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, LotMaster> lotById;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(), lotIds)) {
            lotById = stream.collect(Collectors.toMap(
                    LotMaster::getId, Function.identity()));
        }

        return executions.stream()
                .map(execution -> {
                    BigDecimal available = safeQuantity(execution.getQuantity())
                            .subtract(issuedByExecution.getOrDefault(
                                    execution.getId(), BigDecimal.ZERO))
                            .max(BigDecimal.ZERO);
                    return toOutboundPickingLine(
                            requestDtoByLine.get(execution.getRequestLineId()),
                            execution,
                            taskLineById.get(execution.getTaskLineId()),
                            locationById,
                            lotById.get(execution.getLotId()),
                            available
                    );
                })
                .filter(Objects::nonNull)
                .filter(dto -> dto.getAvailableQuantity()
                        > ApplicationConstants.EPSILON.doubleValue())
                .toList();
    }

    private WmsRequestLineRefDTO toOutboundPickingLine(
            WmsRequestLineRefDTO requestLine,
            WmsPickingExecution execution,
            WmsTaskLine taskLine,
            Map<Long, WarehouseLocationDTO> locationById,
            LotMaster lot,
            BigDecimal available
    ) {
        if (requestLine == null || execution == null) {
            return null;
        }
        WarehouseLocationDTO physicalLocation = locationById.get(
                execution.getSourceLocationId());
        WarehouseLocationDTO stagingLocation = locationById.get(
                execution.getTargetLocationId());
        WarehouseLocationDTO inventoryLocation = locationById.get(
                execution.getInventoryLocationId());

        return WmsRequestLineRefDTO.builder()
                .id(execution.getRequestLineId())
                .pickingTaskId(execution.getTaskId())
                .pickingTaskLineId(execution.getTaskLineId())
                .pickingExecutionId(execution.getId())
                .requestAllocationId(execution.getRequestAllocationId())
                .allocationIds(List.of(execution.getRequestAllocationId()))
                .locationLotCode(taskLine != null ? taskLine.getLocationLotCode() : null)
                .itemId(execution.getItemId())
                .itemCode(requestLine.getItemCode())
                .itemName(requestLine.getItemName())
                .reqQuantity(requestLine.getReqQuantity())
                .executedQuantity(requestLine.getExecutedQuantity())
                .availableQuantity(available.doubleValue())
                .claimedQuantity(safeQuantity(execution.getQuantity())
                        .subtract(available).doubleValue())
                .pickedQuantity(safeQuantity(execution.getQuantity()).doubleValue())
                .remainingToClaim(available.doubleValue())
                .unit(execution.getUnit())
                .unitPrice(requestLine.getUnitPrice())
                .amount(requestLine.getAmount())
                .siteId(execution.getSiteId())
                .siteCode(requestLine.getSiteCode())
                .warehouseId(execution.getWarehouseId())
                .warehouseCode(requestLine.getWarehouseCode())
                .locationId(execution.getInventoryLocationId())
                .locationCode(inventoryLocation != null ? inventoryLocation.getCode() : null)
                .locationName(inventoryLocation != null ? inventoryLocation.getName() : null)
                .inventoryLevel(execution.getInventoryLocationId() == null
                        ? "WAREHOUSE" : "LOCATION")
                .inventoryLocationRequired(execution.getInventoryLocationId() != null)
                .inventoryLocationId(execution.getInventoryLocationId())
                .inventoryLocationCode(inventoryLocation != null
                        ? inventoryLocation.getCode() : null)
                .inventoryLocationName(inventoryLocation != null
                        ? inventoryLocation.getName() : null)
                .fromLocationId(execution.getSourceLocationId())
                .fromLocationCode(physicalLocation != null
                        ? physicalLocation.getCode() : null)
                .fromLocationName(physicalLocation != null
                        ? physicalLocation.getName() : null)
                .lotId(execution.getLotId())
                .lotCode(lot != null ? lot.getCode() : null)
                .toLocationId(execution.getTargetLocationId())
                .toLocationCode(stagingLocation != null
                        ? stagingLocation.getCode() : null)
                .toLocationName(stagingLocation != null
                        ? stagingLocation.getName() : null)
                .build();
    }

    /**
     * Danh sách REQ-TRN đã duyệt và còn số lượng có thể tạo giao dịch điều chuyển.
     * Phase 1 tính phần còn lại theo requested - executed; Phase 2 sẽ bổ sung lượng đang claim.
     */
    @Transactional(readOnly = true)
    public Page<WmsRequestHeaderRefDTO> searchAvailableTransferRequests(
            RequestContext context,
            WmsRequestSearch search,
            Pageable pageable
    ) {
        WmsRequestSearch criteria = search != null ? search : new WmsRequestSearch();

        Page<WmsRequestHeader> page = requestHeaderRepo.searchAvailableTransfer(
                context.getCompanyId(),
                criteria.getSafeKeyword(),
                ApplicationConstants.WmsRequestType.REQ_TRN.getCode(),
                criteria.getResolvedModes(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(),
                ApplicationConstants.EPSILON,
                pageable
        );

        Set<Long> headerIds = page.getContent().stream()
                .map(WmsRequestHeader::getId)
                .collect(Collectors.toSet());
        List<WmsRequestLine> lines = headerIds.isEmpty()
                ? List.of()
                : requestLineRepo.findAllByCompanyIdAndHeaderIdIn(
                context.getCompanyId(),
                headerIds
        );
        Map<Long, BigDecimal> activeClaims = transferExecutionService
                .loadActiveClaimByRequestLine(context, lines);
        Map<Long, List<WmsRequestLine>> linesByHeader = lines.stream()
                .collect(Collectors.groupingBy(WmsRequestLine::getHeaderId));

        List<WmsRequestHeaderRefDTO> result = page.getContent().stream()
                .map(header -> {
                    List<WmsRequestLine> requestLines = linesByHeader.getOrDefault(
                            header.getId(),
                            List.of()
                    );
                    List<WmsRequestLine> availableLines = requestLines.stream()
                            .filter(line -> getAvailableTransferQuantity(
                                    line,
                                    activeClaims
                            ).compareTo(ApplicationConstants.EPSILON) > 0)
                            .toList();
                    BigDecimal requested = requestLines.stream()
                            .map(WmsRequestLine::getReqQuantity)
                            .map(this::safeQuantity)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal available = availableLines.stream()
                            .map(line -> getAvailableTransferQuantity(
                                    line,
                                    activeClaims
                            ))
                            .reduce(BigDecimal.ZERO, BigDecimal::add);

                    return WmsRequestHeaderRefDTO.transfer(
                            header,
                            availableLines.size(),
                            requested.doubleValue(),
                            available.doubleValue()
                    );
                })
                .toList();

        return new PageImpl<>(result, pageable, page.getTotalElements());
    }

    /** Trả các dòng nguồn -> đích còn khả dụng của một REQ-TRN. */
    @Transactional(readOnly = true)
    public List<WmsRequestLineRefDTO> getAvailableTransferLines(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requestHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), requestId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data,
                        requestId
                ));

        boolean availableHeader = ApplicationConstants.WmsRequestType.REQ_TRN.getCode()
                .equalsIgnoreCase(header.getType())
                && Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(header.getState());
        if (!availableHeader) {
            return List.of();
        }

        List<WmsRequestLineRefDTO> referenceLines = getJoinedReferenceLines(
                context,
                header.getCode(),
                false
        );
        Set<Long> lineIds = referenceLines.stream()
                .map(WmsRequestLineRefDTO::getId)
                .collect(Collectors.toSet());
        Map<Long, BigDecimal> activeClaims = transferExecutionService
                .loadActiveClaimByRequestLineIds(context, lineIds);

        return referenceLines.stream()
                .peek(dto -> applyTransferAvailability(dto, activeClaims))
                .filter(dto -> dto.getAvailableQuantity() != null
                        && dto.getAvailableQuantity()
                        > ApplicationConstants.EPSILON.doubleValue())
                .toList();
    }

    /**
     * Đọc dòng tham chiếu và mã master-data bằng một query join duy nhất.
     */
    private List<WmsRequestLineRefDTO> getJoinedReferenceLines(
            RequestContext context,
            String requestCode,
            Boolean pendingOnly
    ) {
        WmsRequestHeader header = requestHeaderRepo
                .findByCompanyIdAndCode(context.getCompanyId(), requestCode)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data,
                        requestCode
                ));

        return requestLineRepo.findReferenceLines(
                        context.getCompanyId(),
                        header.getCode()
                ).stream()
                .filter(line -> !Boolean.TRUE.equals(pendingOnly)
                        || getAvailableQuantity(line)
                        .compareTo(ApplicationConstants.EPSILON) > 0)
                .map(line -> WmsRequestLineRefDTO.fromProjection(
                        line,
                        getAvailableQuantity(line).doubleValue()
                ))
                .toList();
    }

    private WmsRequestHeader requireAvailableOutboundHeader(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requestHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), requestId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data,
                        requestId
                ));

        boolean available = ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(header.getType())
                && Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(header.getState());
        if (!available) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    header.getCode(),
                    header.getStatus()
            );
        }
        return header;
    }

    private BigDecimal getAvailableQuantity(WmsRequestLineRefProjection line) {
        return safeQuantity(line.getReqQuantity())
                .subtract(safeQuantity(line.getExecutedQuantity()))
                .max(BigDecimal.ZERO);
    }

    private Map<Long, OutboundLineQuantity> buildOutboundQuantityByLine(
            RequestContext context,
            List<WmsRequestLine> lines
    ) {
        Set<Long> lineIds = lines.stream()
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());

        if (lineIds.isEmpty()) {
            return Map.of();
        }

        Map<Long, List<ItemWarehouseAllocation>> allocationsByLine;

        try (Stream<ItemWarehouseAllocation> stream = allocationRepo.findData(
                context.getCompanyId(),
                Set.of(-1L),
                lineIds,
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                Set.of(
                        ApplicationConstants.AllocationState.CANCELLED.name(),
                        ApplicationConstants.AllocationState.RELEASED.name()
                )
        )) {
            allocationsByLine = stream.collect(Collectors.groupingBy(
                    ItemWarehouseAllocation::getTransactionId
            ));
        }

        Map<Long, List<WmsRequestFulfillment>> fulfillmentByLine;

        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(context.getCompanyId(), lineIds)) {
            fulfillmentByLine = stream.collect(Collectors.groupingBy(
                    WmsRequestFulfillment::getRequestLineId
            ));
        }

        Map<Long, OutboundLineQuantity> result = new HashMap<>();

        for (WmsRequestLine line : lines) {
            List<ItemWarehouseAllocation> allocations = allocationsByLine.getOrDefault(
                    line.getId(),
                    List.of()
            );

            List<WmsRequestFulfillment> fulfillments = fulfillmentByLine.getOrDefault(
                    line.getId(),
                    List.of()
            );

            BigDecimal remainingAllocation = allocations.stream()
                    .map(ItemWarehouseAllocation::getRemainingQuantity)
                    .map(this::safeQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal claimed = fulfillments.stream()
                    .filter(this::isNonCancelledFulfillment)
                    .filter(fulfillment -> ApplicationConstants.TransactionType.GI.getValue()
                            .equals(fulfillment.getDocumentType()))
                    .map(WmsRequestFulfillment::getClaimedQuantity)
                    .map(this::safeQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal issued = fulfillments.stream()
                    .filter(fulfillment -> ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                            .equals(fulfillment.getState()))
                    .filter(fulfillment -> ApplicationConstants.TransactionType.GI.getValue()
                            .equals(fulfillment.getDocumentType()))
                    .map(WmsRequestFulfillment::getIssuedQuantity)
                    .map(this::safeQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal picked = fulfillments.stream()
                    .filter(this::isNonCancelledFulfillment)
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .map(WmsRequestFulfillment::getPickedQuantity)
                    .map(this::safeQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal planned = fulfillments.stream()
                    .filter(this::isNonCancelledFulfillment)
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .map(fulfillment -> safeQuantity(fulfillment.getClaimedQuantity())
                            .subtract(safeQuantity(fulfillment.getIssuedQuantity()))
                            .max(BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal openGiClaim = fulfillments.stream()
                    .filter(this::isNonCancelledFulfillment)
                    .filter(fulfillment -> ApplicationConstants.TransactionType.GI.getValue()
                            .equals(fulfillment.getDocumentType()))
                    .filter(fulfillment -> !ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                            .equals(fulfillment.getState()))
                    .map(WmsRequestFulfillment::getClaimedQuantity)
                    .map(this::safeQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal unclaimedPlan = planned
                    .subtract(openGiClaim)
                    .max(BigDecimal.ZERO);

            BigDecimal remainingToPlan = remainingAllocation
                    .subtract(unclaimedPlan)
                    .max(BigDecimal.ZERO);

            BigDecimal remainingToClaim = remainingAllocation.min(
                    picked.subtract(claimed).max(BigDecimal.ZERO)
            );

            List<Long> allocationIds = allocations.stream()
                    .map(ItemWarehouseAllocation::getId)
                    .toList();

            result.put(
                    line.getId(),
                    new OutboundLineQuantity(
                            planned,
                            claimed,
                            picked,
                            issued,
                            remainingToPlan,
                            remainingToClaim,
                            allocationIds
                    )
            );
        }

        return result;
    }

    private Map<Long, OutboundQuantitySummary> buildOutboundSummaryByHeader(
            RequestContext context,
            List<WmsRequestLine> lines
    ) {
        Map<Long, OutboundLineQuantity> quantityByLine = buildOutboundQuantityByLine(
                context,
                lines
        );

        Map<Long, List<WmsRequestLine>> linesByHeader = lines.stream()
                .collect(Collectors.groupingBy(WmsRequestLine::getHeaderId));

        Map<Long, OutboundQuantitySummary> result = new HashMap<>();

        linesByHeader.forEach((headerId, requestLines) -> {
            BigDecimal requested = requestLines.stream()
                    .map(WmsRequestLine::getReqQuantity)
                    .map(this::safeQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal claimed = requestLines.stream()
                    .map(line -> quantityByLine.getOrDefault(
                            line.getId(),
                            OutboundLineQuantity.empty()
                    ).claimed())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal planned = requestLines.stream()
                    .map(line -> quantityByLine.getOrDefault(
                            line.getId(),
                            OutboundLineQuantity.empty()
                    ).planned())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal picked = requestLines.stream()
                    .map(line -> quantityByLine.getOrDefault(
                            line.getId(),
                            OutboundLineQuantity.empty()
                    ).picked())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal issued = requestLines.stream()
                    .map(line -> quantityByLine.getOrDefault(
                            line.getId(),
                            OutboundLineQuantity.empty()
                    ).issued())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal remaining = requestLines.stream()
                    .map(line -> quantityByLine.getOrDefault(
                            line.getId(),
                            OutboundLineQuantity.empty()
                    ).remainingToClaim())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            int availableLineCount = (int) requestLines.stream()
                    .map(line -> quantityByLine.getOrDefault(
                            line.getId(),
                            OutboundLineQuantity.empty()
                    ).remainingToClaim())
                    .filter(quantity -> quantity.compareTo(ApplicationConstants.EPSILON) > 0)
                    .count();

            result.put(
                    headerId,
                    new OutboundQuantitySummary(
                            requested,
                            planned,
                            picked,
                            claimed,
                            issued,
                            remaining,
                            availableLineCount
                    )
            );
        });

        return result;
    }

    private WmsRequestHeaderRefDTO summarizePickingRequest(
            WmsRequestHeader header,
            List<WmsRequestLine> lines,
            Map<Long, OutboundLineQuantity> quantityByLine
    ) {
        BigDecimal requested = BigDecimal.ZERO;
        BigDecimal planned = BigDecimal.ZERO;
        BigDecimal picked = BigDecimal.ZERO;
        BigDecimal remainingToPlan = BigDecimal.ZERO;
        int availableLineCount = 0;

        for (WmsRequestLine line : lines) {
            OutboundLineQuantity quantity = quantityByLine.getOrDefault(
                    line.getId(),
                    OutboundLineQuantity.empty()
            );
            requested = requested.add(safeQuantity(line.getReqQuantity()));
            planned = planned.add(quantity.planned());
            picked = picked.add(quantity.picked());
            remainingToPlan = remainingToPlan.add(quantity.remainingToPlan());
            if (quantity.remainingToPlan()
                    .compareTo(ApplicationConstants.EPSILON) > 0) {
                availableLineCount++;
            }
        }

        return WmsRequestHeaderRefDTO.picking(
                header,
                availableLineCount,
                requested.doubleValue(),
                planned.doubleValue(),
                picked.doubleValue(),
                remainingToPlan.doubleValue()
        );
    }

    private WmsRequestLineRefDTO applyPickingAvailability(
            WmsRequestLineRefDTO dto,
            OutboundLineQuantity quantity
    ) {
        if (dto == null) {
            return null;
        }
        dto.setPlannedQuantity(quantity.planned().doubleValue());
        dto.setPickedQuantity(quantity.picked().doubleValue());
        dto.setIssuedQuantity(quantity.issued().doubleValue());
        dto.setRemainingToPlan(quantity.remainingToPlan().doubleValue());
        dto.setAvailableQuantity(quantity.remainingToPlan().doubleValue());
        dto.setAllocationIds(quantity.allocationIds());
        return dto;
    }

    private boolean isNonCancelledFulfillment(WmsRequestFulfillment fulfillment) {
        return !Set.of(
                ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                ApplicationConstants.WmsFulfillmentState.RELEASED.name()
        ).contains(fulfillment.getState());
    }

    private BigDecimal safeQuantity(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }

    private Map<Long, BigDecimal> loadActiveGrQuantityByRequestLine(
            RequestContext context,
            List<WmsRequestLine> requestLines
    ) {
        Set<Long> requestLineIds = requestLines.stream()
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());

        if (requestLineIds.isEmpty()) {
            return Map.of();
        }

        try (Stream<ReferenceQuantityProjection> stream = invTransactionRepo
                .sumActiveQuantityByReferenceIds(
                        context.getCompanyId(),
                        requestLineIds,
                        ApplicationConstants.TransactionType.GR.getValue(),
                        Set.of(
                                ApplicationConstants.STATUS_NEW,
                                ApplicationConstants.STATUS_PENDING
                        )
                )) {
            return stream.collect(Collectors.toMap(
                    ReferenceQuantityProjection::getRefId,
                    projection -> safeQuantity(projection.getQuantity())
            ));
        }
    }

    private BigDecimal getAvailableInboundQuantity(
            WmsRequestLine line,
            Map<Long, BigDecimal> activeGrQuantityByRequestLine
    ) {
        return safeQuantity(line.getReqQuantity())
                .subtract(safeQuantity(line.getExecutedQuantity()))
                .subtract(activeGrQuantityByRequestLine.getOrDefault(
                        line.getId(),
                        BigDecimal.ZERO
                ))
                .max(BigDecimal.ZERO);
    }

    private Map<Long, LotMaster> getLotMap(Long companyId, Set<Long> lotIds) {
        if (lotIds.isEmpty()) {
            return Map.of();
        }

        try (Stream<LotMaster> stream = lotMasterRepo.streamAllByCompanyIdAndIdIn(
                companyId,
                lotIds
        )) {
            return stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity(),
                    (first, ignored) -> first
            ));
        }
    }

    private record OutboundLineQuantity(
            BigDecimal planned,
            BigDecimal claimed,
            BigDecimal picked,
            BigDecimal issued,
            BigDecimal remainingToPlan,
            BigDecimal remainingToClaim,
            List<Long> allocationIds
    ) {
        private static OutboundLineQuantity empty() {
            return new OutboundLineQuantity(
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    List.of()
            );
        }
    }

    private record OutboundQuantitySummary(
            BigDecimal requested,
            BigDecimal planned,
            BigDecimal picked,
            BigDecimal claimed,
            BigDecimal issued,
            BigDecimal remainingToClaim,
            Integer availableLineCount
    ) {
        private static OutboundQuantitySummary empty() {
            return new OutboundQuantitySummary(
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    0
            );
        }
    }

    private void normalizeInboundMode(WmsRequestHeaderDTO header, List<WmsRequestLineDTO> lines) {
        if (header == null || !ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(header.getType())) {
            if (header != null) header.setMode(null);
            return;
        }

        ApplicationConstants.WmsRequestMode mode = ApplicationConstants.WmsRequestMode.fromCode(header.getMode());
        if (mode == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_mode, header.getMode());
        }

        List<WmsRequestLineDTO> safeLines = CollectionUtils.isEmpty(lines) ? List.of() : lines;
        if (mode == ApplicationConstants.WmsRequestMode.PO) {
            boolean invalidPoLine = safeLines.isEmpty() || safeLines.stream().anyMatch(line ->
                    line == null
                            || !ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(line.getRefType())
                            || line.getRefId() == null
                            || StringUtils.isBlank(line.getRefHeaderCode()));
            if (invalidPoLine) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_invalid_mode,
                        header.getMode());
            }
        } else {
            boolean containsSourceReference = safeLines.stream().anyMatch(line ->
                    line != null
                            && (ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(line.getRefType())
                            || line.getRefId() != null
                            || !StringUtils.isBlank(line.getRefHeaderCode())));
            if (containsSourceReference) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_invalid_mode,
                        header.getMode());
            }
        }

        header.setMode(mode.getCode());
    }

    private BigDecimal getAvailableQuantity(WmsRequestLine line) {
        BigDecimal required = line != null && line.getReqQuantity() != null
                ? line.getReqQuantity() : BigDecimal.ZERO;
        BigDecimal executed = line != null && line.getExecutedQuantity() != null
                ? line.getExecutedQuantity() : BigDecimal.ZERO;
        return required.subtract(executed).max(BigDecimal.ZERO);
    }

    private BigDecimal getAvailableTransferQuantity(
            WmsRequestLine line,
            Map<Long, BigDecimal> activeClaims
    ) {
        return getAvailableQuantity(line)
                .subtract(activeClaims.getOrDefault(line.getId(), BigDecimal.ZERO))
                .max(BigDecimal.ZERO);
    }

    private void applyTransferAvailability(
            WmsRequestLineRefDTO dto,
            Map<Long, BigDecimal> activeClaims
    ) {
        BigDecimal claimed = activeClaims.getOrDefault(dto.getId(), BigDecimal.ZERO);
        BigDecimal requested = dto.getReqQuantity() != null
                ? BigDecimal.valueOf(dto.getReqQuantity())
                : BigDecimal.ZERO;
        BigDecimal executed = dto.getExecutedQuantity() != null
                ? BigDecimal.valueOf(dto.getExecutedQuantity())
                : BigDecimal.ZERO;
        BigDecimal available = requested
                .subtract(executed)
                .subtract(claimed)
                .max(BigDecimal.ZERO);

        dto.setClaimedQuantity(claimed.doubleValue());
        dto.setRemainingToClaim(available.doubleValue());
        dto.setAvailableQuantity(available.doubleValue());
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
