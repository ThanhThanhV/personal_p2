package com.xdp.inv.service;

import com.xdp.inv.dto.request.AuditDetailRequest;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.dto.request.InvAuditRequest;
import com.xdp.inv.dto.response.InvAuditInvolveResponse;
import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.dto.response.ItemAuditDetail;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.dto.search.InvAuditDetailSearch;
import com.xdp.inv.dto.search.InvAuditSearch;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import io.vertx.core.json.JsonObject;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvAuditService {

    final InvAuditRepo invAuditRepo;
    final InvAuditDetailRepo invAuditDetailRepo;
    final LotMasterRepo lotMasterRepo;
    final ItemRepo itemRepo;
    final WarehouseRepo warehouseRepo;

    final LotService lotService;
    final SiteService siteService;
    final InvolveService involveService;

    final SupportService supportService;
    final EntityReferenceResolver entityReferenceResolver;
    // final WorkflowConfigService workflowConfigService;
    final WorkflowService workflowService;
    final RedisLockService redisLockService;
    final com.xdp.inv.service.support.AuditStorageValidator auditStorageValidator;
    final com.xdp.inv.repository.WarehouseLocationRepo warehouseLocationRepo;
    final TransactionTemplate transactionTemplate;
    final LogSyncDataService logSyncDataService;

    /**
     * Tạo mới invAudit
     */
    @Transactional
    public InvAudit create(RequestContext context, InvAuditRequest request) {
        request.setCode(generateCode(context));

        if (invAuditRepo.existsByCodeAndCompanyId(request.getCode(), context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
        }

        // Validate dữ liệu
        validateRequest(request);
        resolveReferenceIds(context, request);
        InvAudit invAudit = InvAudit.of(context, request);
        invAudit = invAuditRepo.save(invAudit);
        // Tạo InvAuditDetail từ LotMaster dựa vào siteId và warehouseId
//        createAuditDetailsFromLotMasters(context, invAudit);
        involveService.createInvolve(context, InvAudit.class.getSimpleName(), invAudit.getId(), request.getInvolves());
        return invAudit;
    }

    @Transactional
    public void createAuditDetail(RequestContext context, AuditDetailRequest request) {
        if (request == null || request.getAuditId() == null || request.getAuditId() <= 0
                || (!request.isAllWarehouse() && (request.getWarehouseCode() == null
                || request.getWarehouseCode().isBlank() || request.getLots() == null
                || request.getLots().isEmpty() || request.getLots().stream().anyMatch(code -> code == null || code.isBlank())))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        InvAudit invAudit = findLockedEditableAudit(context, request.getAuditId());
        if (request.isAllWarehouse()) {
            createAuditDetailsFromLotMasters(context, invAudit);
        } else {
            Long warehouseId = warehouseRepo.findByCompanyIdAndCode(
                    context.getCompanyId(), request.getWarehouseCode())
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_found_warehouse))
                    .getId();
            if (!Objects.equals(warehouseId, invAudit.getWarehouseId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
            }
            List<LotMaster> lotMasters;
            try (Stream<LotMaster> stream = lotService.findByCodes(context, request.getLots())) {
                lotMasters = stream.toList();
                if (request.getLots() == null || request.getLots().isEmpty()
                        || lotMasters.size() != request.getLots().size()
                        || lotMasters.stream().map(LotMaster::getCode).collect(Collectors.toSet()).size() != request.getLots().size()) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
                }
            }
            // List<LotMaster> lotMasters = invAuditDetailRepo.getLotIdsAudit(context.getCompanyId(), invAudit.getId(), request.getLots());
            createAuditDetailsFromLotMasters(context, invAudit, lotMasters);
        }
    }

    /**
     * Tạo InvAuditDetail từ LotMaster dựa vào siteId và warehouseId
     */
    private void createAuditDetailsFromLotMasters(RequestContext context, InvAudit invAudit) {
        log.info("Tạo InvAuditDetail từ LotMaster cho siteId: {} và warehouseId: {}",
                invAudit.getSiteId(), invAudit.getWarehouseId());
        // Tìm tất cả LotMaster theo siteId và warehouseId
        List<LotMaster> lotMasters = lotMasterRepo.findLotByAuditByIds(
                context.getCompanyId(),
                invAudit.getSiteId(),
                invAudit.getWarehouseId(), invAudit.getLocationId(), invAudit.getId()
        );
        createAuditDetailsFromLotMasters(context, invAudit, lotMasters);
    }

    /**
     * Tạo InvAuditDetail từ LotMaster dựa vào siteId và warehouseId
     */
    @Transactional
    public void createAuditDetailsFromLotMasters(RequestContext context, InvAudit invAudit, List<LotMaster> lotMasters) {
        invAudit = findLockedEditableAudit(context, invAudit.getId());
        if (invAudit.getLocationId() != null) {
            auditStorageValidator.resolve(context, null, invAudit.getSiteId(), null, invAudit.getWarehouseId(), null, invAudit.getLocationId());
        }
        log.info("Tạo InvAuditDetail từ LotMaster cho siteId: {} và warehouseId: {}", invAudit.getSiteId(), invAudit.getWarehouseId());
        if (lotMasters == null || lotMasters.isEmpty()) {
            log.warn("Không tìm thấy LotMaster nào cho siteId: {} và warehouseId: {}", invAudit.getSiteId(), invAudit.getWarehouseId());
            return;
        }
        log.info("Tìm thấy {} LotMaster để tạo InvAuditDetail", lotMasters.size());
        // Tạo InvAuditDetail cho mỗi LotMaster
        validateLotScope(invAudit, lotMasters);
        validateSelectedItems(context, invAudit, lotMasters);
        // Bo lot da co trong chinh audit theo mot query; retry khong tao detail trung.
        Set<Long> existingLots = invAuditDetailRepo.findByCompanyIdAndAuditIdOrderById(context.getCompanyId(), invAudit.getId())
                .stream().map(InvAuditDetail::getLotId).collect(Collectors.toSet());
        lotMasters = lotMasters.stream().filter(lot -> !existingLots.contains(lot.getId())).toList();
        Long auditId = invAudit.getId();
        List<InvAuditDetail> auditDetails = lotMasters.stream()
                .map(lotMaster -> InvAuditDetail.of(context, auditId, lotMaster))
                .collect(Collectors.toList());
        // Lưu tất cả InvAuditDetail
        invAuditDetailRepo.saveAll(auditDetails);
        log.info("Đã tạo thành công {} InvAuditDetail", auditDetails.size());
    }

    /**
     * Cập nhật invAudit
     */
    @Transactional
    public InvAudit update(RequestContext context, Long id, InvAuditRequest request) {
        log.info("Cập nhật invAudit với id: {}", id);
        InvAudit existing = findLockedEditableAudit(context, id);
        if (request.getStatus() != null && !Objects.equals(request.getStatus(), existing.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        if (!existing.getCode().equals(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_not_update);
        }
        // Validate dữ liệu
        validateRequest(request);
        resolveReferenceIds(context, request);
        validateScopeChange(context, existing, request.getSiteId(), request.getWarehouseId(), request.getLocationId());
        existing.update(context, request);
        existing = invAuditRepo.save(existing);
        involveService.updateInvolve(context, InvAudit.class.getSimpleName(), existing.getId(), request.getInvolves());
        return existing;
    }

    /**
     * Tìm invAudit theo ID
     */
    @Transactional(readOnly = true)
    public InvAuditInvolveResponse findById(RequestContext context, Long id) {
        log.info("Tìm invAudit với id: {}", id);
        InvAudit invAudit = invAuditRepo.findByIdAndCompanyId(id, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        Set<Involve> involves = involveService.findById(context, InvAudit.class.getSimpleName(), invAudit.getId());
        Site site = siteService.findById(context, invAudit.getSiteId());
        Warehouse warehouse = warehouseRepo.findByCompanyIdAndId(context.getCompanyId(), invAudit.getWarehouseId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        InvAuditInvolveResponse response = InvAuditInvolveResponse.of(
                invAudit, warehouse.getCode(), site.getCode(), Involve.toMap(involves));
        if (invAudit.getLocationId() != null) {
            response.setLocationCode(warehouseLocationRepo.findByCompanyIdAndId(context.getCompanyId(), invAudit.getLocationId())
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage)).getCode());
        }
        response.buildConfigWorkflow();
        return response;
    }

    @Transactional(readOnly = true)
    public InvAudit getByCode(RequestContext context, String code) {
        return invAuditRepo.getByCode(context.getCompanyId(), code)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
    }

    /**
     * Tìm kiếm invAudit với phân trang
     */
    @Transactional(readOnly = true)
    public Page<InvAuditResponse> search(RequestContext context, InvAuditSearch search, Pageable pageable) {
        entityReferenceResolver.resolve(context, search);
        log.info("Tìm kiếm invAudit với điều kiện: {}", search);
        if (search.getStatusWork() == -1) {
            return invAuditRepo.search(
                    context.getCompanyId(), context.getRequester(), search.getCode(),
                    search.getSiteId(),
                    search.getWarehouseId(), search.getLocationId(),
                    search.getPeriod(), search.getFromDate(), search.getToDate(),
                    search.getCreators(), search.getStatus(), pageable
            );
        }
        return invAuditRepo.searchWithTask(
                context.getCompanyId(), context.getRequester(), search.getCode(),
                search.getSiteId(),
                search.getWarehouseId(), search.getLocationId(),
                search.getPeriod(), search.getFromDate(), search.getToDate(),
                search.getCreators(), search.getStatus(), search.getStatusWork(), pageable
        );
    }

    public TaskCountResponse countTask(RequestContext context) {
        return invAuditRepo.countTaskSummary(context.getCompanyId(), context.getRequester());
    }

    /**
     * Tìm invAudit entity theo ID (dùng nội bộ)
     */
    public InvAudit findByIdEntity(RequestContext context, Long id) {
        InvAudit invAudit = invAuditRepo.findById(id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.lot_not_found));

        if (!invAudit.getCompanyId().equals(context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }

        return invAudit;
    }

    /**
     * Validate request data
     */
    private void validateRequest(InvAuditRequest request) {
        if (request.getCode() == null || request.getCode().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_required);
        }

        /*if (request.getName() == null || request.getName().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_name_required);
        }*/

        if (request.getFromDate() != null && request.getToDate() != null &&
                request.getFromDate().isAfter(request.getToDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
    }

    private void resolveReferenceIds(RequestContext context, InvAuditRequest request) {
        var storage = auditStorageValidator.resolve(context, request.getSiteCode(), request.getSiteId(),
                request.getWarehouseCode(), request.getWarehouseId(), request.getLocationCode(), request.getLocationId());
        request.setSiteId(storage.siteId());
        request.setWarehouseId(storage.warehouseId());
        request.setLocationId(storage.locationId());
    }

    /**
     * Cập nhật số lượng kiểm kê cho một InvAuditDetail
     */
    @Transactional
    public List<InvAuditDetail> updateAuditQuantity(RequestContext context, List<AuditQuantityRequest> requests) {
        if (requests == null || requests.isEmpty()) throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        Map<Long, AuditQuantityRequest> requestMap = new LinkedHashMap<>();
        for (AuditQuantityRequest request : requests) {
            if (request == null || request.getId() == null || request.getQuantity() == null
                    || request.getQuantity().signum() < 0 || requestMap.putIfAbsent(request.getId(), request) != null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
        }
        List<InvAuditDetail> details = lockEditableDetails(context, requestMap.keySet());
        details = details.stream().map(detail -> {
            AuditQuantityRequest request = requestMap.get(detail.getId());
            BigDecimal storedQuantity = validateCountQuantity(detail, request.getQuantity());
            detail.updateAuditQuantity(context,
                    new AuditQuantityRequest(request.getId(), storedQuantity, request.getReason()));
            return detail;
        }).toList();
        return invAuditDetailRepo.saveAll(details);
    }

    private BigDecimal validateCountQuantity(InvAuditDetail detail, BigDecimal quantity) {
        try {
            // Hai cot NUMERIC(38,6) phai luu chinh xac; DB khong duoc tu lam tron ket qua kiem ke.
            BigDecimal storedQuantity = quantity.setScale(6, RoundingMode.UNNECESSARY);
            BigDecimal available = detail.getAvailable() == null ? BigDecimal.ZERO : detail.getAvailable();
            BigDecimal discrepancy = storedQuantity.subtract(available).setScale(6, RoundingMode.UNNECESSARY);
            if (storedQuantity.precision() <= 38 && discrepancy.precision() <= 38) return storedQuantity;
        } catch (ArithmeticException ignored) {
            // Du lieu khong the bieu dien chinh xac o scale cua cot.
        }
        throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_count_quantity,
                detail.getId(), quantity);
    }

    @Transactional
    public void cancelAuditItem(RequestContext context, Map<String, Set<Long>> payload) {
        Set<Long> ids = payload == null ? null : payload.get("ids");
        List<InvAuditDetail> rows = lockEditableDetails(context, ids);
        if (rows.stream().anyMatch(row -> !ApplicationConstants.AuditState.INIT.name().equals(row.getState()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        if (invAuditDetailRepo.cancelAudit(context.getCompanyId(), ApplicationConstants.AuditState.INIT.name(), ids) != ids.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
    }

    /**
     * Lấy danh sách InvAuditDetail theo auditId
     */
    @Transactional(readOnly = true)
    public Page<ItemAuditDetail> getBySearch(RequestContext context, Long auditId, InvAuditDetailSearch search, Pageable pageable) {
        if (search == null) search = new InvAuditDetailSearch();
        search.validateFilters();
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId()).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.getBySearch(context.getCompanyId(), auditId, search, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemAuditDetail> search(RequestContext context, String auditCode, InvAuditDetailSearch search, Pageable pageable) {
        if (search == null) search = new InvAuditDetailSearch();
        search.validateFilters();
        return invAuditDetailRepo.search(context.getCompanyId(), auditCode, search, pageable);
    }

    @Transactional(readOnly = true)
    public List<ItemAuditDetail> getByList(RequestContext context, Long auditId, InvAuditDetailSearch search) {
        if (search == null) search = new InvAuditDetailSearch();
        search.validateFilters();
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId()).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.getByList(context.getCompanyId(), auditId, search).toList();
    }

    @Transactional
    public InvAudit startRequest(RequestContext context, Long id) {
        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id));
        InvAudit entity = invAuditRepo
                .findByIdAndCompanyId(id, context.getCompanyId())
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, id));

        Set<Integer> statusAllows = Set.of(
                ApplicationConstants.STATUS_NEW,
                ApplicationConstants.STATUS_RE_OPEN
        );
        if (!statusAllows.contains(entity.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }

        validateStoredScope(context, entity);
        String entityName = StringUtils.toEntityName(InvAudit.class);

        // WorkflowConfig workflowConfig = workflowConfigService.findByEntityAndType(context, entityName, null);

        // log.info("---> InvAuditService.startRequest() ---> workflowCode: {}, entityName: {}, rootType: {}", workflowConfig.getWorkflowCode(), entityName, null);

        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(entity).getMap());
        workflowService.startRequest(context, entity.getId(), entityName, ApplicationConstants.WorkflowRootType.AUDIT.name(), entity.getName(), variables);

        entity.setStatus(ApplicationConstants.STATUS_PENDING);
        invAuditRepo.save(entity);

        return entity;
    }

    @Transactional
    public InvAudit cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        Integer processStatus = Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED);

        // Validate trang thai
        ValidateUtils.validateStatusCancel(processStatus);

        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), rootId));

        InvAudit entity = invAuditRepo
                .findByIdAndCompanyId(rootId, context.getCompanyId())
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, rootId));

        // Audit da duyet la snapshot nguon cua ADJ; khong huy de lam mat lien ket/han muc.
        if (!Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING).contains(entity.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }

        if (Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            entity.setStatus(processStatus);
            invAuditRepo.save(entity);
            return entity;
        }

        String entityName = StringUtils.toEntityName(InvAudit.class);
        workflowService.cancelRequest(context, entity.getId(), entityName, ApplicationConstants.WorkflowRootType.AUDIT.name());
        entity.setStatus(processStatus);
        invAuditRepo.save(entity);

        return entity;
    }

    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        String code = request == null || request.getRootId() == null ? ApplicationConstants.WorkflowRootType.AUDIT.name() : request.getRootId().toString();
        // Bao ca loi flush/commit: transaction ket thuc truoc khi log REQUIRES_NEW duoc luu.
        logSyncDataService.logProcessVoid(context, code,
                "InvAuditService.finishRequest() ---> Status: " + status, ApplicationConstants.WorkflowRootType.AUDIT.name(),
                () -> transactionTemplate.executeWithoutResult(transaction -> finishRequestInTransaction(context, status, request)), true);
    }

    private void finishRequestInTransaction(RequestContext context, Integer status, WorkflowRequest request) {
        if (request == null || request.getRootId() == null || request.getRootId() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        if (status == null || !Set.of(ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED).contains(status)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_workflow_status, status);
        }
        String state = Optional.ofNullable(request.getState()).orElse(StringUtils.EMPTY);
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);

        if (Objects.equals(rootId, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }

        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), rootId));

        InvAudit rootEntity = invAuditRepo
                .findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, rootId));

        if (!Objects.equals(rootEntity.getStatus(), ApplicationConstants.STATUS_PENDING)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }

        if (ApplicationConstants.STATUS_APPROVED.equals(status)) validateStoredScope(context, rootEntity);
        rootEntity.setStatus(status);
        if (!ObjectUtils.isEmpty(state)) {
            rootEntity.setState(state);
        }

        // Lay du lieu va luu
        // rootId la ID dau phieu; phai cap nhat toan bo dong theo auditId, khong tim dong co id trung dau phieu.
        invAuditDetailRepo.updateWorkflowStatus(context.getCompanyId(), rootId, status,
                context.getRequestTime(), context.getRequester());

        invAuditRepo.saveAndFlush(rootEntity);
    }

    @Transactional
    public void updateAudit(RequestContext context, boolean updateAudit, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);

        if (Objects.equals(rootId, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }

        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), rootId));
        InvAudit rootEntity = invAuditRepo
                .findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, rootId));

        rootEntity.setUpdateAudit(updateAudit);
        invAuditRepo.save(rootEntity);
    }

    @Transactional(readOnly = true)
    public Long countPending(RequestContext context) {
        return invAuditRepo.countPending(context.getCompanyId(), context.getRequester());
    }

    public String generateCode(RequestContext context) {
        return supportService.generateCode(context, ApplicationConstants.EntityType.inv_audit, null, null);
    }

    /** Nguon da duyet bat bien; lay khoa truoc khi doc de dong bo voi writer ADJ. */
    @Transactional
    public InvAudit findLockedEditableAudit(RequestContext context, Long id) {
        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id));
        InvAudit audit = invAuditRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, id));
        if (!Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING).contains(audit.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        return audit;
    }


    /** Pham vi khong duoc doi khi detail da luu vi available/gia la snapshot theo bucket cu. */
    public void validateScopeChange(RequestContext context, InvAudit existing, Long siteId, Long warehouseId, Long locationId) {
        if ((!Objects.equals(existing.getSiteId(), siteId) || !Objects.equals(existing.getWarehouseId(), warehouseId)
                || !Objects.equals(existing.getLocationId(), locationId))
                && invAuditDetailRepo.existsByCompanyIdAndAuditId(context.getCompanyId(), existing.getId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
        }
    }

    /** Phieu cu null location giu pham vi kho; phieu co location phai revalidate cau hinh khi gui/duyet. */
    private void validateStoredScope(RequestContext context, InvAudit audit) {
        if (audit.getLocationId() != null) {
            auditStorageValidator.resolve(context, null, audit.getSiteId(), null, audit.getWarehouseId(), null, audit.getLocationId());
        }
        var rows = invAuditDetailRepo.findByCompanyIdAndAuditIdOrderById(context.getCompanyId(), audit.getId());
        Set<Long> lotIds = rows.stream().map(InvAuditDetail::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (lotIds.size() != rows.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
        }
        try (var stream = lotMasterRepo.findByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            List<LotMaster> lots = stream.toList();
            if (lots.size() != lotIds.size()) throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
            validateLotScope(audit, lots);
            validateSelectedItems(context, audit, lots);
            Map<Long, LotMaster> byId = lots.stream().collect(Collectors.toMap(LotMaster::getId, lot -> lot));
            for (InvAuditDetail row : rows) {
                LotMaster lot = byId.get(row.getLotId());
                if (lot == null || !Objects.equals(row.getCompanyId(), audit.getCompanyId())
                        || !Objects.equals(row.getItemId(), lot.getItemId())) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
                }
            }
        }
    }

    private void validateLotScope(InvAudit audit, List<LotMaster> lots) {
        // Kiem tra tren ban ghi lot that cho ca Web, Mobile va allWarehouse;
        // khong tin bo loc cua API chon lo, tranh luu nham lo khac bucket.
        Set<Long> selected = new HashSet<>();
        for (LotMaster lot : lots) {
            if (lot == null || lot.getId() == null || !selected.add(lot.getId())
                    || !Objects.equals(audit.getCompanyId(), lot.getCompanyId())
                    || !Objects.equals(audit.getSiteId(), lot.getSiteId())
                    || !Objects.equals(audit.getWarehouseId(), lot.getWarehouseId())
                    || (audit.getLocationId() != null && !Objects.equals(audit.getLocationId(), lot.getLocationId()))
                    || !Objects.equals(lot.getStatus(), ApplicationConstants.ENTITY_ACTIVE)
                    || lot.getItemId() == null || lot.getUnit() == null || lot.getUnit().isBlank()
                    || lot.getUnitCost() == null || lot.getUnitCost().signum() < 0) {
                throw invalidSelectedLot(audit, lot);
            }
        }
    }

    private BusinessException invalidSelectedLot(InvAudit audit, LotMaster lot) {
        return new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_lot,
                lot == null ? "-" : Objects.toString(lot.getCode(), Objects.toString(lot.getId(), "-")),
                audit.getId(), audit.getSiteId(), audit.getWarehouseId(), audit.getLocationId(),
                lot == null ? "-" : lot.getSiteId(), lot == null ? "-" : lot.getWarehouseId(),
                lot == null ? "-" : lot.getLocationId(), lot == null ? "-" : lot.getStatus());
    }

    private void validateSelectedItems(RequestContext context, InvAudit audit, List<LotMaster> lots) {
        // Khong co FK item/lot tren moi DB; doc hang theo batch de chan lot mo coi.
        Set<Long> itemIds = lots.stream().map(LotMaster::getItemId).collect(Collectors.toSet());
        if (itemIds.isEmpty()) return;
        Set<Long> existing;
        try (var stream = itemRepo.findByCompanyIdAndIds(context.getCompanyId(), itemIds)) {
            existing = stream.map(Item::getId).collect(Collectors.toSet());
        }
        if (existing.size() != itemIds.size()) {
            LotMaster missing = lots.stream().filter(lot -> !existing.contains(lot.getItemId())).findFirst().orElse(null);
            throw invalidSelectedLot(audit, missing);
        }
    }

    /** Doc ID audit truoc de lay khoa, sau do moi tai entity detail; tranh dung entity cu khi cho khoa. */
    private List<InvAuditDetail> lockEditableDetails(RequestContext context, Set<Long> ids) {
        if (ids == null || ids.isEmpty() || ids.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        Set<Long> auditIds = new HashSet<>(invAuditDetailRepo.findAuditIdsByDetailIds(context.getCompanyId(), ids));
        if (auditIds.isEmpty() || auditIds.contains(null)) throw new BusinessException(ApplicationConstants.ValidationCode.not_found);
        redisLockService.acquireItemLocksUntilTransactionCompletion(auditIds.stream()
                .map(id -> RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id)).sorted().toList());
        List<InvAuditDetail> rows;
        try (Stream<InvAuditDetail> stream = invAuditDetailRepo.findByCompanyIdAndIdIn(context.getCompanyId(), ids)) {
            rows = stream.toList();
        }
        if (rows.size() != ids.size() || rows.stream().anyMatch(row -> !auditIds.contains(row.getAuditId()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        List<InvAudit> audits = invAuditRepo.findByCompanyIdAndIdIn(context.getCompanyId(), auditIds);
        if (audits.size() != auditIds.size() || audits.stream().anyMatch(audit ->
                !Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING).contains(audit.getStatus()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        return rows;
    }

}
