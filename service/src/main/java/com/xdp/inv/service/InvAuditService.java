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
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.custom.InvAuditDetailCustomRepo;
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
    final InvAuditDetailCustomRepo invAuditDetailCustomRepo;
    final LotMasterRepo lotMasterRepo;
    final WarehouseRepo warehouseRepo;

    final LotService lotService;
    final SiteService siteService;
    final InvolveService involveService;

    final SupportService supportService;
    final EntityReferenceResolver entityReferenceResolver;
    // final WorkflowConfigService workflowConfigService;
    final WorkflowService workflowService;
    final RedisLockService redisLockService;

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
        InvAudit invAudit = invAuditRepo.findByIdAndCompanyId(request.getAuditId(), context.getCompanyId()).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        if (request.isAllWarehouse()) {
            createAuditDetailsFromLotMasters(context, invAudit);
        } else {
            Long warehouseId = warehouseRepo.findByCompanyIdAndCode(
                    context.getCompanyId(), request.getWarehouseCode())
                    .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_found_warehouse))
                    .getId();
            List<LotMaster> lotMasters;
            try (Stream<LotMaster> stream = lotService.findByCodes(context, request.getLots())) {
                lotMasters = stream.filter(lot -> warehouseId.equals(lot.getWarehouseId())).toList();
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
                invAudit.getWarehouseId(), invAudit.getId()
        );
        createAuditDetailsFromLotMasters(context, invAudit, lotMasters);
    }

    /**
     * Tạo InvAuditDetail từ LotMaster dựa vào siteId và warehouseId
     */
    public void createAuditDetailsFromLotMasters(RequestContext context, InvAudit invAudit, List<LotMaster> lotMasters) {
        log.info("Tạo InvAuditDetail từ LotMaster cho siteId: {} và warehouseId: {}", invAudit.getSiteId(), invAudit.getWarehouseId());
        if (lotMasters.isEmpty()) {
            log.warn("Không tìm thấy LotMaster nào cho siteId: {} và warehouseId: {}", invAudit.getSiteId(), invAudit.getWarehouseId());
            return;
        }
        log.info("Tìm thấy {} LotMaster để tạo InvAuditDetail", lotMasters.size());
        // Tạo InvAuditDetail cho mỗi LotMaster
        List<InvAuditDetail> auditDetails = lotMasters.stream()
                .map(lotMaster -> InvAuditDetail.of(context, invAudit.getId(), lotMaster))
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
        InvAudit existing = findByIdEntity(context, id);
        if (!existing.getCode().equals(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_not_update);
        }
        // Validate dữ liệu
        validateRequest(request);
        resolveReferenceIds(context, request);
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
                    search.getWarehouseId(),
                    search.getPeriod(), search.getFromDate(), search.getToDate(),
                    search.getCreators(), search.getStatus(), pageable
            );
        }
        return invAuditRepo.searchWithTask(
                context.getCompanyId(), context.getRequester(), search.getCode(),
                search.getSiteId(),
                search.getWarehouseId(),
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
        Site site = siteService.findByCode(context, request.getSiteCode());
        Warehouse warehouse = warehouseRepo.findByCompanyIdAndCode(
                        context.getCompanyId(), request.getWarehouseCode())
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.transaction_validate_not_found_warehouse));
        if (!Objects.equals(warehouse.getSiteId(), site.getId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        request.setSiteId(site.getId());
        request.setWarehouseId(warehouse.getId());
    }

    /**
     * Cập nhật số lượng kiểm kê cho một InvAuditDetail
     */
    @Transactional
    public List<InvAuditDetail> updateAuditQuantity(RequestContext context, List<AuditQuantityRequest> requests) {
        log.info("Cập nhật số lượng kiểm kê cho auditDetailIds với số lượng: {}", requests.size());
        Map<Long, AuditQuantityRequest> requestMap = requests.stream().collect(Collectors.toMap(AuditQuantityRequest::getId, item -> item));
        List<InvAuditDetail> details = invAuditDetailRepo.findByCompanyIdAndIdIn(context.getCompanyId(), requestMap.keySet()).toList();
        details.stream().map(InvAuditDetail::getAuditId).filter(Objects::nonNull).distinct().forEach(auditId -> {
            if (redisLockService != null) {
                redisLockService.acquireTransactionLock(
                        RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), auditId));
            }
            InvAudit audit = invAuditRepo.findByCompanyIdAndId(context.getCompanyId(), auditId)
                    .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, auditId));
            if (!Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING).contains(audit.getStatus())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
            }
        });
        details = details.stream().map(detail -> {
            detail.updateAuditQuantity(context, requestMap.get(detail.getId()));
            return detail;
        }).toList();
        return invAuditDetailRepo.saveAll(details);
    }

    @Transactional
    public void cancelAuditItem(RequestContext context, Map<String, Set<Long>> payload) {
        Set<Long> ids = payload.get("ids");
        invAuditDetailRepo.cancelAudit(context.getCompanyId(), ApplicationConstants.AuditState.INIT.name(), ids);
    }

    /**
     * Lấy danh sách InvAuditDetail theo auditId
     */
    @Transactional(readOnly = true)
    public Page<ItemAuditDetail> getBySearch(RequestContext context, Long auditId, InvAuditDetailSearch search, Pageable pageable) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId()).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.getBySearch(context.getCompanyId(), auditId, search.getLotCode(), search.getItemCode(), search.getState(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemAuditDetail> search(RequestContext context, String auditCode, InvAuditDetailSearch search, Pageable pageable) {
        return invAuditDetailRepo.search(context.getCompanyId(), auditCode, search.getLotCode(), search.getItemCode(), search.getState(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public List<ItemAuditDetail> getByList(RequestContext context, Long auditId, InvAuditDetailSearch search) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId()).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.getByList(context.getCompanyId(), auditId, search.getLotCode(), search.getItemCode(), search.getState(), search.getStatus()).toList();
    }

    @Transactional
    public InvAudit startRequest(RequestContext context, Long id) {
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

        String entityName = StringUtils.toEntityName(InvAudit.class);

        // WorkflowConfig workflowConfig = workflowConfigService.findByEntityAndType(context, entityName, null);

        // log.info("---> InvAuditService.startRequest() ---> workflowCode: {}, entityName: {}, rootType: {}", workflowConfig.getWorkflowCode(), entityName, null);

        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(entity).getMap());
        workflowService.startRequest(context, entity.getId(), entityName, "AUDIT", entity.getName(), variables);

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

        InvAudit entity = invAuditRepo
                .findByIdAndCompanyId(rootId, context.getCompanyId())
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, rootId));

        if (Objects.equals(entity.getStatus(), ApplicationConstants.STATUS_NEW)) {
            entity.setStatus(processStatus);
            invAuditRepo.save(entity);
            return entity;
        }

        String entityName = StringUtils.toEntityName(InvAudit.class);
        workflowService.cancelRequest(context, entity.getId(), entityName, null);
        entity.setStatus(processStatus);
        invAuditRepo.save(entity);

        return entity;
    }

    @Transactional
    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        String state = Optional.ofNullable(request.getState()).orElse(StringUtils.EMPTY);
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);

        if (Objects.equals(rootId, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }

        InvAudit rootEntity = invAuditRepo
                .findByCompanyIdAndId(context.getCompanyId(), rootId)
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, rootId));

        rootEntity.setStatus(status);
        if (ObjectUtils.isEmpty(state)) {
            rootEntity.setState(state);
        }

        // Lay du lieu va luu
        // rootId la ID dau phieu; phai cap nhat toan bo dong theo auditId, khong tim dong co id trung dau phieu.
        List<InvAuditDetail> details = invAuditDetailRepo.findByCompanyIdAndAuditIdOrderById(context.getCompanyId(), rootId).stream()
                .peek(item -> item.setStatus(rootEntity.getStatus())).toList();
        invAuditDetailCustomRepo.processSaveAll(context, details);

        invAuditRepo.save(rootEntity);
    }

    @Transactional
    public void updateAudit(RequestContext context, boolean updateAudit, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);

        if (Objects.equals(rootId, 0L)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }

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

}
