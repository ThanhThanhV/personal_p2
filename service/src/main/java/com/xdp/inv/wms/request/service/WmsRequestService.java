package com.xdp.inv.wms.request.service;

import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.dto.*;
import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import com.xdp.inv.wms.request.handler.process_save.WmsRequestProcessSaveHandler;
import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.custom.WmsRequestLineCustomRepo;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;
import com.xdp.inv.wms.request.service.command.WmsRequestCommandService;
import com.xdp.inv.wms.request.service.outbound.query.WmsPickingSourceQueryService;
import com.xdp.inv.wms.request.service.query.WmsRequestQueryService;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.inv.wms.request.service.workflow.WmsRequestWorkflowService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.inv.wms.validation.WmsDocumentCodeValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.tenant.TenantNotFoundException;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sql.DataSource;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsRequestService {

    private static final int OUTBOUND_SEARCH_BATCH_SIZE = 100;

    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final WmsConfigService wmsConfigService;
    private final WmsEnrichmentService wmsEnrichmentService;
    private final WmsGiExecutionPolicyService giExecutionPolicyService;
    private final SupportService supportService;
    private final ItemService itemService;
    private final SiteService siteService;
    private final WarehouseService warehouseService;
    private final WarehouseLocationService warehouseLocationService;

    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final WmsRequestLineCustomRepo requestLineCustomRepo;
    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final WmsPickingExecutionRepo pickingExecutionRepo;
    private final WmsPickingIssueLinkRepo pickingIssueLinkRepo;
    private final WmsPickingSourceQueryService pickingSourceQueryService;
    private final WmsRequestQueryService requestQueryService;
    private final WmsRequestCommandService requestCommandService;
    private final WmsRequestAllocationService requestAllocationService;

    private final TenantManager tenantManager;
    private final WmsRequestWorkflowService wmsRequestTransitionService;
    private final LotMasterRepo lotMasterRepo;
    private final ItemWarehouseAllocationRepo allocationRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;

    private final WmsTransferRequestExecutionService transferExecutionService;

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
        } else if (ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equalsIgnoreCase(headerDTO.getTransaction())) {
            refType = ApplicationConstants.WmsRefType.TRANSFER.getCode();
            reqType = ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode();
        } else if (ApplicationConstants.TransactionType.ADJ.name().equalsIgnoreCase(headerDTO.getTransaction())
                || (headerDTO.getTransType() != null && headerDTO.getTransType().toUpperCase().contains("ADJ"))) {
            refType = ApplicationConstants.WmsRefType.AUDIT.getCode();
            reqType = ApplicationConstants.WmsRequestType.REQ_ADJ.getCode();
        }

        // Check if request header already exists to ensure idempotency
        String requestCode = WmsDocumentCodeValidator.normalize("REQ-" + refType + "-" + refCode);
        if (requestHeaderRepo.existsByCompanyIdAndCodeIgnoreCase(context.getCompanyId(), requestCode)) {
            log.info("WMS Request Planning header {} already exists, skipping creation.", requestCode);
            return;
        }

        WmsRequestHeader requestHeader = WmsRequestHeader.of(context, requestCode, reqType);
        if (ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(reqType)) {
            requestHeader.setMode(ApplicationConstants.WmsRequestMode.PO.getCode());
        }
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
        validateDraftStock(context, reqType, requestLines, true);
        requestHeaderRepo.save(requestHeader);
        requestLines.forEach(line -> line.setHeaderId(requestHeader.getId()));

        Set<Long> itemIds = requestLines.stream().map(WmsRequestLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> warehouseIds = requestLines.stream().flatMap(l -> Stream.of(l.getWarehouseId(), l.getToWarehouseId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> locationIds = requestLines.stream().flatMap(l -> Stream.of(l.getLocationId(), l.getToLocationId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> lotIds = requestLines.stream().map(WmsRequestLine::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemService.findMapByIds(context, itemIds);
        Map<Long, WarehouseDTO> warehouseMap = warehouseIds.isEmpty() ? Map.of() : warehouseService.findMapByIds(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locationMap = locationIds.isEmpty()
                ? Map.of()
                : warehouseLocationService.findMapByIds(context, locationIds);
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
        }
        headerDTO.setCode(WmsDocumentCodeValidator.normalize(requestCode));

        String lockKey = RedisLockService.LockKeyBuilder.wmsRequestCode(context.getCompanyId(), headerDTO.getCode());
        return redisLockService.execute(lockKey,
                () -> transactionTemplate.execute(status -> createRequestLocked(context, request)));
    }

    private WmsRequestResponse createRequestLocked(RequestContext context, WmsRequest request) {
        WmsRequestHeaderDTO headerDTO = request.getHeader();
        List<WmsRequestLineDTO> lineDTOs = request.getLines();

        // Check if code is already taken
        if (requestHeaderRepo.existsByCompanyIdAndCodeIgnoreCase(context.getCompanyId(), headerDTO.getCode())) {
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

        List<WmsRequestLine> lines = lineDTOs.stream()
                .map(dto -> WmsRequestLine.ofNew(context, header.getCode(), dto))
                .collect(Collectors.toList());

        wmsEnrichmentService.enrichRequestLinesFromLineDTOs(context, lines, lineDTOs);
        infoMessages.putAll(validateDraftStock(context, header.getType(), lines, showError));
        if (!infoMessages.isEmpty()) {
            return new WmsRequestResponse().buildInfoResponse(headerDTO, infoMessages);
        }

        WmsRequestHeader savedHeader = requestHeaderRepo.save(header);
        log.info("Created WMS Request Header: code={}, type={}", savedHeader.getCode(), savedHeader.getType());
        lines.forEach(line -> line.setHeaderId(savedHeader.getId()));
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
        WmsDocumentCodeValidator.validateUnchanged(header.getCode(), headerDTO.getCode());
        headerDTO.setCode(header.getCode());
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

        List<WmsRequestLine> existingLines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        Set<Long> updatedLineIds = CollectionUtils.isEmpty(lineDTOs) ? Set.of() : lineDTOs.stream()
                .map(WmsRequestLineDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> retainedItemIds = new HashSet<>();
        Map<Long, WmsRequestLine> existingLineMap = CollectionUtils.isEmpty(existingLines) ? Map.of() : existingLines.stream()
                .filter(line -> CollectionUtils.isEmpty(deleteIds) || !deleteIds.contains(line.getId()))
                .peek(line -> {
                    if (!updatedLineIds.contains(line.getId()) && line.getItemId() != null) {
                        retainedItemIds.add(line.getItemId());
                    }
                })
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));
        try {
            itemService.validateActiveItems(context, retainedItemIds);
        } catch (BusinessException error) {
            ApplicationConstants.ValidationCode itemError =
                    ApplicationConstants.ValidationCode.item_validate_non_inventory_type.getCode().equals(error.getCode())
                            ? ApplicationConstants.ValidationCode.item_validate_non_inventory_type
                            : ApplicationConstants.ValidationCode.item_validate_inactive;
            if (showError || !itemError.getCode().equals(error.getCode())) {
                throw error;
            }
            handleInfoMessages(true, infoMessages, 0L, "itemCode",
                    itemError, error.getArgs());
            return new WmsRequestResponse().buildInfoResponse(headerDTO, infoMessages);
        }

        List<WmsRequestLine> linesToSave = prepareRequestLines(context, header, lineDTOs, existingLineMap);
        wmsEnrichmentService.enrichRequestLinesFromLineDTOs(context, linesToSave, lineDTOs);
        infoMessages.putAll(validateDraftStock(context, header.getType(),
                effectiveRequestLines(existingLineMap, linesToSave), showError));
        if (!infoMessages.isEmpty()) {
            return new WmsRequestResponse().buildInfoResponse(headerDTO, infoMessages);
        }

        header.setWmsConfigData(configData);
        header.setWmsConfigVersion(Objects.toString(
                configData.get(WmsConfigService.SNAPSHOT_VERSION_KEY), null));
        header.updateFromDTO(context, headerDTO);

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

        linesToSave = applyRequestLineChanges(linesToSave, existingLineMap);
        WmsRequestHeader savedHeader = requestHeaderRepo.save(header);
        List<WmsRequestLine> savedLines = requestLineRepo.saveAll(linesToSave);

        if (processSaveHandler != null) {
            processSaveHandler.postProcess(context, savedHeader, savedLines);
        }

        headerDTO.setId(savedHeader.getId());
        return new WmsRequestResponse().buildInfoResponse(headerDTO, infoMessages);
    }

    public void deleteRequest(RequestContext context, Long id) {
        requestCommandService.delete(context, id);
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
        return requestQueryService.search(context, search, pageable);
    }

    @Transactional(readOnly = true)
    public TaskCountResponse countTaskSummary(RequestContext context, String type) {
        return requestQueryService.count(context, type);
    }

    @Transactional(readOnly = true)
    public List<WmsRequestHeaderDTO> exportRequests(RequestContext context, WmsRequestSearch search) {
        return requestQueryService.export(context, search);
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

        Map<Long, ItemDTO> itemMap = itemIds.isEmpty() ? Map.of() : itemService.findMapByIds(context, itemIds);
        Map<Long, SiteDTO> siteMap = siteIds.isEmpty() ? Map.of() : siteService.findMapByIds(context, siteIds);
        Map<Long, WarehouseDTO> whMap = whIds.isEmpty() ? Map.of() : warehouseService.findMapByIds(context, whIds);
        Map<Long, WarehouseLocationDTO> locMap = locIds.isEmpty() ? Map.of() : warehouseLocationService.findMapByIds(context, locIds);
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
        WmsDocumentCodeValidator.validateStored(header.getCode());

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        List<WmsRequestLine> existingLines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        Map<Long, WmsRequestLine> existingLineMap = CollectionUtils.isEmpty(existingLines) ? Map.of() : existingLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));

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

        Set<Long> updatedLineIds = CollectionUtils.isEmpty(lineDTOs) ? Set.of() : lineDTOs.stream()
                .map(WmsRequestLineDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        itemService.validateActiveItems(context, existingLines.stream()
                .filter(line -> !updatedLineIds.contains(line.getId()))
                .map(WmsRequestLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet()));
        List<WmsRequestLine> linesToSave = prepareRequestLines(context, header, lineDTOs, existingLineMap);
        wmsEnrichmentService.enrichRequestLinesFromLineDTOs(context, linesToSave, lineDTOs);
        validateDraftStock(context, header.getType(), effectiveRequestLines(existingLineMap, linesToSave), true);
        linesToSave = applyRequestLineChanges(linesToSave, existingLineMap);
        List<WmsRequestLine> savedLines = requestLineRepo.saveAll(linesToSave);

        if (processSaveHandler != null) {
            processSaveHandler.postProcess(context, header, savedLines);
        }

        return infoMessages;
    }

    private Map<Long, List<InfoMessageDTO>> validateDraftStock(
            RequestContext context, String type, List<WmsRequestLine> lines, boolean showError) {
        return ApplicationConstants.WmsRequestType.REQ_GI.getCode().equalsIgnoreCase(type)
                ? requestAllocationService.validateDraftStock(context, lines, showError) : Map.of();
    }

    private List<WmsRequestLine> prepareRequestLines(
            RequestContext context,
            WmsRequestHeader header,
            List<WmsRequestLineDTO> dtos,
            Map<Long, WmsRequestLine> existing
    ) {
        List<WmsRequestLine> lines = new ArrayList<>();
        if (CollectionUtils.isEmpty(dtos)) {
            return lines;
        }
        for (WmsRequestLineDTO dto : dtos) {
            WmsRequestLine original = dto.getId() != null ? existing.get(dto.getId()) : null;
            WmsRequestLine candidate;
            if (original != null) {
                // Khong sua entity managed truoc validate: showError=false co the tra loi va commit.
                candidate = new WmsRequestLine();
                BeanUtils.copyProperties(original, candidate);
                candidate.updateFromDTO(context, dto);
            } else {
                candidate = WmsRequestLine.ofNew(context, header.getCode(), dto);
                candidate.setHeaderId(header.getId());
            }
            lines.add(candidate);
        }
        return lines;
    }

    private List<WmsRequestLine> effectiveRequestLines(
            Map<Long, WmsRequestLine> existing,
            List<WmsRequestLine> changed
    ) {
        Set<Long> changedIds = changed.stream()
                .map(WmsRequestLine::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<WmsRequestLine> effective = new ArrayList<>(changed);
        existing.values().stream().filter(line -> !changedIds.contains(line.getId())).forEach(effective::add);
        return effective;
    }

    private List<WmsRequestLine> applyRequestLineChanges(
            List<WmsRequestLine> candidates,
            Map<Long, WmsRequestLine> existing
    ) {
        return candidates.stream().map(candidate -> {
            WmsRequestLine target = candidate.getId() != null ? existing.get(candidate.getId()) : null;
            if (target == null) {
                return candidate;
            }
            BeanUtils.copyProperties(candidate, target);
            return target;
        }).toList();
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
        return wmsRequestTransitionService.start(context, id);
    }

    public WmsRequestHeader cancelRequest(
            RequestContext context, Integer status, WorkflowRequest request) {
        return wmsRequestTransitionService.cancel(context, status, request);
    }

    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        wmsRequestTransitionService.finish(context, status, request);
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
                || !ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equalsIgnoreCase(header.getState())) {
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
                header.getId(),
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
        List<WmsRequestHeaderRefDTO> content = new ArrayList<>();
        long total = 0;
        long offset = pageable.isPaged() ? pageable.getOffset() : 0;
        Pageable candidatePage = PageRequest.of(0, OUTBOUND_SEARCH_BATCH_SIZE,
                pageable.getSort().and(Sort.by(Sort.Direction.DESC, "id")));

        // Loc bang cung dong nguon voi API chi tiet truoc khi tinh total va chia trang.
        while (true) {
            Slice<WmsTask> candidates = taskRepo.searchAvailableOutboundPickingTasks(
                    context.getCompanyId(), criteria.getSafeKeyword(),
                    ApplicationConstants.WmsTaskType.PICKING.getCode(),
                    Set.of(ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED),
                    ApplicationConstants.WmsTaskState.CANCELLED.getCode(), outboundExecutionStates(), candidatePage);
            if (candidates.isEmpty()) {
                break;
            }
            OutboundReferenceBatch batch = loadOutboundReferenceRows(context, candidates.getContent());
            for (WmsTask task : candidates) {
                List<WmsRequestLineRefDTO> rows = batch.linesByTask().getOrDefault(task.getId(), List.of());
                int availableLines = (int) rows.stream().filter(this::hasOutboundQuantity).count();
                if (availableLines == 0) {
                    continue;
                }
                if (total >= offset && (pageable.isUnpaged() || content.size() < pageable.getPageSize())) {
                    double picked = sumOutboundQuantity(rows, WmsRequestLineRefDTO::getPickedQuantity);
                    double claimed = sumOutboundQuantity(rows, WmsRequestLineRefDTO::getClaimedQuantity);
                    double available = sumOutboundQuantity(rows, WmsRequestLineRefDTO::getAvailableQuantity);
                    content.add(WmsRequestHeaderRefDTO.outboundPicking(task,
                            batch.requestByTask().get(task.getId()), availableLines, picked, claimed, available));
                }
                total++;
            }
            if (!candidates.hasNext()) {
                break;
            }
            candidatePage = candidatePage.next();
        }
        return new PageImpl<>(content, pageable, total);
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
        return pickingSourceQueryService.search(context, search, pageable);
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
        return pickingSourceQueryService.getRequestLines(context, requestId);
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
        return pickingSourceQueryService.getLocationLines(context, requestId);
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

        return loadOutboundReferenceRows(context, List.of(task)).linesByTask()
                .getOrDefault(task.getId(), List.of()).stream()
                .filter(this::hasOutboundQuantity)
                .toList();
    }

    private Set<String> outboundExecutionStates() {
        return Set.of(ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name());
    }

    private boolean hasOutboundQuantity(WmsRequestLineRefDTO line) {
        return line.getAvailableQuantity() != null
                && line.getAvailableQuantity() > ApplicationConstants.EPSILON.doubleValue();
    }

    private double sumOutboundQuantity(
            List<WmsRequestLineRefDTO> lines,
            Function<WmsRequestLineRefDTO, Double> quantity
    ) {
        return lines.stream().map(quantity).map(BigDecimal::valueOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue();
    }

    private OutboundReferenceBatch loadOutboundReferenceRows(RequestContext context, List<WmsTask> tasks) {
        Set<Long> taskIds = tasks.stream().map(WmsTask::getId).collect(Collectors.toSet());
        List<WmsPickingExecution> executions;
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo.streamAllByCompanyIdAndTaskIdInAndStateIn(
                context.getCompanyId(), taskIds, outboundExecutionStates())) {
            executions = stream.filter(execution -> Objects.equals(execution.getStatus(), ApplicationConstants.STATUS_ACTIVE))
                    .sorted(Comparator.comparing(WmsPickingExecution::getId)).toList();
        }
        if (executions.isEmpty()) {
            return new OutboundReferenceBatch(Map.of(), Map.of());
        }

        Set<Long> requestIds = executions.stream().map(WmsPickingExecution::getRequestHeaderId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, WmsRequestHeader> requestById = requestIds.isEmpty() ? Map.of() : requestHeaderRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), requestIds).stream()
                .collect(Collectors.toMap(WmsRequestHeader::getId, Function.identity()));
        Map<Long, WmsRequestLineRefProjection> requestLines = requestIds.isEmpty() ? Map.of() : requestLineRepo
                .findReferenceLinesByHeaderIds(context.getCompanyId(), requestIds).stream()
                .collect(Collectors.toMap(WmsRequestLineRefProjection::getId, Function.identity()));
        Set<Long> executionIds = executions.stream().map(WmsPickingExecution::getId).collect(Collectors.toSet());
        Map<Long, BigDecimal> claimedByExecution = loadIssuedByPickingExecution(context, executionIds);
        Set<Long> taskLineIds = executions.stream().map(WmsPickingExecution::getTaskLineId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, WmsTaskLine> taskLines = taskLineIds.isEmpty() ? Map.of() : taskLineRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), taskLineIds).stream()
                .collect(Collectors.toMap(WmsTaskLine::getId, Function.identity()));
        Set<Long> allocationIds = executions.stream().map(WmsPickingExecution::getRequestAllocationId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ItemWarehouseAllocation> allocations;
        try (Stream<ItemWarehouseAllocation> stream = allocationIds.isEmpty() ? Stream.empty()
                : allocationRepo.findByCompanyIdAndIdIn(context.getCompanyId(), allocationIds)) {
            allocations = stream.collect(Collectors.toMap(ItemWarehouseAllocation::getId, Function.identity()));
        }
        Set<Long> lotIds = executions.stream().map(WmsPickingExecution::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, LotMaster> lots = getLotMap(context.getCompanyId(), lotIds);
        Set<Long> locationIds = executions.stream().flatMap(execution -> Stream.of(execution.getSourceLocationId(),
                        execution.getTargetLocationId(), execution.getInventoryLocationId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, WarehouseLocationDTO> locations = locationIds.isEmpty() ? Map.of()
                : warehouseLocationService.findMapByIds(context, locationIds);
        Map<Long, List<WmsPickingExecution>> byTask = executions.stream()
                .collect(Collectors.groupingBy(WmsPickingExecution::getTaskId));
        Map<Long, List<WmsRequestLineRefDTO>> linesByTask = new HashMap<>();
        Map<Long, WmsRequestHeader> requestByTask = new HashMap<>();
        Instant at = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();

        // Moi task phai thuoc mot REQ-GI hoac mot nhiem vu Picking co nguon tu DO.
        // Toan bo I/O da nap theo batch, vong lap chi doi chieu lien ket va map response.
        Set<Long> itemIds = taskLines.values().stream().map(WmsTaskLine::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ItemDTO> items = itemIds.isEmpty() ? Map.of() : itemService.findMapByIds(context, itemIds);

        Set<Long> siteIds = taskLines.values().stream().map(WmsTaskLine::getSiteId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, SiteDTO> sites = siteIds.isEmpty() ? Map.of() : siteService.findMapByIds(context, siteIds);

        Set<Long> warehouseIds = taskLines.values().stream().map(WmsTaskLine::getWarehouseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, WarehouseDTO> warehouses = warehouseIds.isEmpty() ? Map.of() : warehouseService.findMapByIds(context, warehouseIds);

        for (WmsTask task : tasks) {
            List<WmsPickingExecution> taskExecutions = byTask.getOrDefault(task.getId(), List.of());
            if (taskExecutions.isEmpty()) {
                continue;
            }

            Set<Long> taskRequestIds = taskExecutions.stream().map(WmsPickingExecution::getRequestHeaderId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());

            boolean isReqGiBased = !taskRequestIds.isEmpty() && taskRequestIds.size() == 1
                    && taskExecutions.stream().allMatch(e -> e.getRequestHeaderId() != null);

            if (isReqGiBased) {
                WmsRequestHeader request = requestById.get(taskRequestIds.iterator().next());
                if (!isAvailableOutboundHeader(request)) {
                    continue;
                }
                List<WmsRequestLineRefDTO> rows = new ArrayList<>();
                for (WmsPickingExecution execution : taskExecutions) {
                    if (execution.getRequestLineId() == null || execution.getTaskLineId() == null
                            || execution.getLotId() == null || execution.getRequestAllocationId() == null) {
                        continue;
                    }
                    WmsRequestLineRefProjection requestLine = requestLines.get(execution.getRequestLineId());
                    WmsTaskLine taskLine = taskLines.get(execution.getTaskLineId());
                    LotMaster lot = lots.get(execution.getLotId());
                    ItemWarehouseAllocation allocation = allocations.get(execution.getRequestAllocationId());
                    if (!isUsableOutboundReference(execution, requestLine, taskLine, lot, allocation, at)) {
                        continue;
                    }
                    BigDecimal available = safeQuantity(execution.getQuantity())
                            .subtract(claimedByExecution.getOrDefault(execution.getId(), BigDecimal.ZERO))
                            .max(BigDecimal.ZERO);
                    rows.add(toOutboundPickingLine(WmsRequestLineRefDTO.fromProjection(requestLine, 0),
                            execution, taskLine, locations, lot, available));
                }
                linesByTask.put(task.getId(), rows);
                requestByTask.put(task.getId(), request);
            } else {
                // Nhanh DO-origin Picking Task (execution khong co requestHeaderId, taskLine co refType == 'DO')
                boolean isDoBased = taskExecutions.stream().allMatch(execution -> {
                    WmsTaskLine taskLine = taskLines.get(execution.getTaskLineId());
                    return taskLine != null && ("DO".equalsIgnoreCase(taskLine.getRefType())
                            || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(taskLine.getRefType()));
                });
                if (isDoBased) {
                    List<WmsRequestLineRefDTO> rows = new ArrayList<>();
                    for (WmsPickingExecution execution : taskExecutions) {
                        if (execution.getTaskLineId() == null || execution.getLotId() == null) {
                            continue;
                        }
                        WmsTaskLine taskLine = taskLines.get(execution.getTaskLineId());
                        LotMaster lot = lots.get(execution.getLotId());
                        if (taskLine == null || lot == null || !matchesOutboundLot(execution, lot, at)) {
                            continue;
                        }
                        BigDecimal available = safeQuantity(execution.getQuantity())
                                .subtract(claimedByExecution.getOrDefault(execution.getId(), BigDecimal.ZERO))
                                .max(BigDecimal.ZERO);
                        ItemDTO item = items.get(execution.getItemId());
                        SiteDTO site = sites.get(execution.getSiteId());
                        WarehouseDTO warehouse = warehouses.get(execution.getWarehouseId());
                        rows.add(toOutboundDoPickingLine(task, execution, taskLine, locations, lot, available, item, site, warehouse));
                    }
                    linesByTask.put(task.getId(), rows);
                    requestByTask.put(task.getId(), null);
                }
            }
        }
        return new OutboundReferenceBatch(linesByTask, requestByTask);
    }

    private boolean isAvailableOutboundHeader(WmsRequestHeader request) {
        return request != null
                && ApplicationConstants.WmsRequestType.REQ_GI.getCode().equalsIgnoreCase(request.getType())
                && Objects.equals(request.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode().equals(request.getState());
    }

    private boolean isUsableOutboundReference(
            WmsPickingExecution execution,
            WmsRequestLineRefProjection line,
            WmsTaskLine taskLine,
            LotMaster lot,
            ItemWarehouseAllocation allocation,
            Instant at
    ) {
        return line != null && taskLine != null && lot != null && allocation != null
                && Objects.equals(taskLine.getTaskId(), execution.getTaskId())
                && Objects.equals(taskLine.getRefId(), execution.getRequestLineId())
                && ApplicationConstants.WmsRefType.REQ_GI.getCode().equals(taskLine.getRefType())
                && matchesOutboundRequestLine(execution, line)
                && matchesOutboundLot(execution, lot, at)
                && matchesOutboundAllocation(execution, allocation);
    }

    private boolean matchesOutboundRequestLine(WmsPickingExecution execution, WmsRequestLineRefProjection line) {
        return Objects.equals(line.getHeaderId(), execution.getRequestHeaderId())
                && Objects.equals(line.getItemId(), execution.getItemId())
                && Objects.equals(line.getSiteId(), execution.getSiteId())
                && Objects.equals(line.getWarehouseId(), execution.getWarehouseId())
                && Objects.equals(line.getLocationId(), execution.getInventoryLocationId())
                && (line.getLotId() == null || Objects.equals(line.getLotId(), execution.getLotId()))
                && Objects.equals(line.getUnit(), execution.getUnit())
                && !StringUtils.isBlank(line.getItemCode()) && !StringUtils.isBlank(line.getSiteCode())
                && !StringUtils.isBlank(line.getWarehouseCode()) && !StringUtils.isBlank(execution.getUnit());
    }

    private boolean matchesOutboundLot(WmsPickingExecution execution, LotMaster lot, Instant at) {
        return Objects.equals(lot.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                && !StringUtils.isBlank(lot.getCode()) && LotService.isNotExpired(lot.getExpiredDate(), at)
                && Objects.equals(lot.getItemId(), execution.getItemId())
                && Objects.equals(lot.getSiteId(), execution.getSiteId())
                && Objects.equals(lot.getWarehouseId(), execution.getWarehouseId())
                && Objects.equals(lot.getLocationId(), execution.getInventoryLocationId());
    }

    private boolean matchesOutboundAllocation(WmsPickingExecution execution, ItemWarehouseAllocation allocation) {
        return Objects.equals(allocation.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                && (ApplicationConstants.AllocationState.HOLD.name().equals(allocation.getState())
                    || ApplicationConstants.AllocationState.CONFIRMED.name().equals(allocation.getState()))
                && ApplicationConstants.AllocationType.REQ_GI.getValue().equals(allocation.getType())
                && Objects.equals(allocation.getHeaderId(), execution.getRequestHeaderId())
                && Objects.equals(allocation.getTransactionId(), execution.getRequestLineId())
                && execution.getInventoryStockId() != null
                && Objects.equals(allocation.getItemWarehouseId(), execution.getInventoryStockId())
                && Objects.equals(allocation.getItemId(), execution.getItemId())
                && Objects.equals(allocation.getSiteId(), execution.getSiteId())
                && Objects.equals(allocation.getWarehouseId(), execution.getWarehouseId())
                && Objects.equals(allocation.getLocationId(), execution.getInventoryLocationId());
    }

    private record OutboundReferenceBatch(
            Map<Long, List<WmsRequestLineRefDTO>> linesByTask,
            Map<Long, WmsRequestHeader> requestByTask
    ) {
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
        WarehouseLocationDTO physicalLocation = execution.getSourceLocationId() == null ? null : locationById.get(
                execution.getSourceLocationId());
        WarehouseLocationDTO stagingLocation = execution.getTargetLocationId() == null ? null : locationById.get(
                execution.getTargetLocationId());
        WarehouseLocationDTO inventoryLocation = execution.getInventoryLocationId() == null ? null : locationById.get(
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
                .prdOrdId(requestLine.getPrdOrdId())
                .prdOrdCode(requestLine.getPrdOrdCode())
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

    private WmsRequestLineRefDTO toOutboundDoPickingLine(
            WmsTask task,
            WmsPickingExecution execution,
            WmsTaskLine taskLine,
            Map<Long, WarehouseLocationDTO> locationById,
            LotMaster lot,
            BigDecimal available,
            ItemDTO item,
            SiteDTO site,
            WarehouseDTO warehouse
    ) {
        if (taskLine == null || execution == null) {
            return null;
        }
        WarehouseLocationDTO physicalLocation = execution.getSourceLocationId() == null ? null : locationById.get(
                execution.getSourceLocationId());
        WarehouseLocationDTO stagingLocation = execution.getTargetLocationId() == null ? null : locationById.get(
                execution.getTargetLocationId());

        return WmsRequestLineRefDTO.builder()
                .id(taskLine.getId())
                .pickingTaskId(execution.getTaskId())
                .pickingTaskLineId(execution.getTaskLineId())
                .pickingExecutionId(execution.getId())
                .refId(taskLine.getRefId())
                .refHeaderCode(taskLine.getRefHeaderCode())
                .refType("DO")
                .sourceRefType("DO")
                .sourceRefId(taskLine.getRefId())
                .sourceRefHeaderCode(taskLine.getRefHeaderCode())
                .locationLotCode(taskLine.getLocationLotCode())
                .itemId(execution.getItemId())
                .itemCode(item != null ? item.getCode() : null)
                .itemName(item != null ? item.getName() : null)
                .reqQuantity(safeQuantity(taskLine.getQuantity()).doubleValue())
                .executedQuantity(safeQuantity(taskLine.getExecutedQuantity()).doubleValue())
                .availableQuantity(available.doubleValue())
                .claimedQuantity(safeQuantity(execution.getQuantity())
                        .subtract(available).doubleValue())
                .pickedQuantity(safeQuantity(execution.getQuantity()).doubleValue())
                .remainingToClaim(available.doubleValue())
                .unit(execution.getUnit())
                .siteId(execution.getSiteId())
                .siteCode(site != null ? site.getCode() : null)
                .warehouseId(execution.getWarehouseId())
                .warehouseCode(warehouse != null ? warehouse.getCode() : null)
                .locationId(execution.getSourceLocationId())
                .locationCode(physicalLocation != null ? physicalLocation.getCode() : null)
                .locationName(physicalLocation != null ? physicalLocation.getName() : null)
                .inventoryLevel("WAREHOUSE")
                .inventoryLocationRequired(false)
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
     * Danh sách REQ-TRANSFER đã duyệt và còn số lượng có thể tạo giao dịch điều chuyển.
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
                ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode(),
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

    /** Trả các dòng nguồn -> đích còn khả dụng của một REQ-TRANSFER. */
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

        boolean availableHeader = ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode()
                .equalsIgnoreCase(header.getType())
                && Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(header.getState());
        if (!availableHeader) {
            return List.of();
        }

        List<WmsRequestLineRefDTO> referenceLines = getJoinedReferenceLines(
                context,
                header.getId(),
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
            Long requestHeaderId,
            Boolean pendingOnly
    ) {
        WmsRequestHeader header = requestHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), requestHeaderId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_validate_not_found_data,
                        requestHeaderId
                ));

        return requestLineRepo.findReferenceLines(
                        context.getCompanyId(),
                        header.getId()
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

        Map<Long, List<ItemWarehouseAllocation>> allocationsByLine =
                loadActiveRequestAllocations(context, lineIds);
        Map<Long, List<WmsRequestFulfillment>> fulfillmentByLine =
                loadRequestFulfillments(context, lineIds);

        Map<Long, OutboundLineQuantity> result = new HashMap<>();

        for (WmsRequestLine line : lines) {
            List<ItemWarehouseAllocation> allocations = allocationsByLine.getOrDefault(
                    line.getId(), List.of());
            List<WmsRequestFulfillment> fulfillments = fulfillmentByLine.getOrDefault(
                    line.getId(), List.of());
            result.put(line.getId(), calculateOutboundQuantity(allocations, fulfillments));
        }

        return result;
    }

    private Map<Long, List<ItemWarehouseAllocation>> loadActiveRequestAllocations(
            RequestContext context,
            Set<Long> lineIds
    ) {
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
            return stream
                    .filter(allocation -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE, allocation.getStatus()))
                    .filter(allocation -> Set.of(
                            ApplicationConstants.AllocationState.HOLD.name(),
                            ApplicationConstants.AllocationState.CONFIRMED.name()
                    ).contains(allocation.getState()))
                    .collect(Collectors.groupingBy(ItemWarehouseAllocation::getTransactionId));
        }
    }

    private Map<Long, List<WmsRequestFulfillment>> loadRequestFulfillments(
            RequestContext context,
            Set<Long> lineIds
    ) {
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(context.getCompanyId(), lineIds)) {
            return stream.collect(Collectors.groupingBy(WmsRequestFulfillment::getRequestLineId));
        }
    }

    private OutboundLineQuantity calculateOutboundQuantity(
            List<ItemWarehouseAllocation> allocations,
            List<WmsRequestFulfillment> fulfillments
    ) {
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

            return new OutboundLineQuantity(
                            planned,
                            claimed,
                            picked,
                            issued,
                            remainingToPlan,
                            remainingToClaim,
                            allocationIds
                    );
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

    private boolean isNonCancelledFulfillment(WmsRequestFulfillment fulfillment) {
        return Objects.equals(ApplicationConstants.STATUS_ACTIVE, fulfillment.getStatus())
                && !Set.of(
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
                .subtract(safeQuantity(line.getCancelledQuantity()))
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
