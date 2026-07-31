package com.xdp.inv.mobile.service;

import com.xdp.inv.dto.response.InvAuditInvolveResponse;
import com.xdp.inv.mobile.dto.filter.InvAuditDetailMobileFilter;
import com.xdp.inv.mobile.dto.filter.InvAuditMobileFilter;
import com.xdp.inv.mobile.dto.request.AuditDetailMobileRequest;
import com.xdp.inv.mobile.dto.request.AuditQuantityMobileRequest;
import com.xdp.inv.mobile.dto.request.InvAuditMobileRequest;
import com.xdp.inv.mobile.dto.request.WorkflowMobileRequest;
import com.xdp.inv.mobile.dto.response.*;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.InvolveService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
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
public class InvAuditMobileService {

    final InvAuditRepo invAuditRepo;
    final InvAuditDetailRepo invAuditDetailRepo;
    final LotMasterRepo lotMasterRepo;
    final LotService lotService;
    final InvolveService involveService;
    final SupportService supportService;
    final WorkflowService workflowService;
    final SiteService siteService;
    final WarehouseRepo warehouseRepo;

    @Transactional
    public InvAuditCreateMobileResponse create(RequestContext context, InvAuditMobileRequest request) {
        request.setCode(generateCode(context));

        if (invAuditRepo.existsByCodeAndCompanyId(request.getCode(), context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
        }

        // Validate dữ liệu
        validateRequest(request);
        InvAudit invAudit = InvAudit.of(context, request);
        invAudit = invAuditRepo.save(invAudit);
        involveService.createInvolve(context, InvAudit.class.getSimpleName(), invAudit.getId(), request.getInvolves());
        return InvAuditCreateMobileResponse.of(invAudit);
    }

    @Transactional
    public InvAuditUpdateMobileResponse update(RequestContext context, Long id, InvAuditMobileRequest request) {
        log.info("Cập nhật invAudit với id: {}", id);
        InvAudit existing = findByIdEntity(context, id);
        if (!existing.getCode().equals(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_not_update);
        }
        // Validate dữ liệu
        validateRequest(request);
        existing.update(context, request);
        existing = invAuditRepo.save(existing);
        Map<String, Map<String, Map<String, Object>>> involve = involveService
                .updateInvolveMobile(context, InvAudit.class.getSimpleName(), existing.getId(), request.getInvolves());
        return InvAuditUpdateMobileResponse.of(existing, involve);
    }

    /*@Transactional(readOnly = true)
    public InvAuditInvolveMobileResponse findById(RequestContext context, Long id) {
        log.info("Tìm invAudit với id: {}", id);
        InvAudit invAudit = invAuditRepo.findByIdAndCompanyId(id, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        Set<Involve> involves = involveService.findById(context, InvAudit.class.getSimpleName(), invAudit.getId());
        return InvAuditInvolveMobileResponse.of(invAudit, Involve.toMap(involves));
    }*/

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
    public Page<InvAuditMobileResponse> search(RequestContext context, InvAuditMobileFilter search, Pageable pageable) {
        log.info("Tìm kiếm invAudit với điều kiện: {}", search);
        if (search.getStatusWork() == -1) {
            return invAuditRepo.searchMobile(
                    context.getCompanyId(), context.getRequester(),
                    search.getSiteId(),
                    search.getWarehouseId(),
                    search.getFromDate(), search.getToDate(),
                    search.getStatus(), search.getKeyword(), pageable
            );
        }
        return invAuditRepo.searchWithTaskMobile(
                context.getCompanyId(), context.getRequester(),
                search.getSiteId(),
                search.getWarehouseId(),
                search.getFromDate(), search.getToDate(),
                search.getStatus(), search.getStatusWork(), search.getKeyword(), pageable
        );
    }

    @Transactional(readOnly = true)
    public List<ItemAuditDetailMobileResponse> getByList(RequestContext context,
                                                         Long auditId,
                                                         InvAuditDetailMobileFilter search) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.getByListMobile(
                context.getCompanyId(),
                auditId,
                search.getLotCode()).toList();
    }

    @Transactional
    public List<InvAuditDetail> updateAuditQuantity(RequestContext context, List<AuditQuantityMobileRequest> requests) {
        log.info("Cập nhật số lượng kiểm kê cho auditDetailIds với số lượng: {}", requests.size());
        Map<Long, AuditQuantityMobileRequest> requestMap = requests
                .stream()
                .collect(Collectors.toMap(AuditQuantityMobileRequest::getId, item -> item));
        List<InvAuditDetail> details = invAuditDetailRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), requestMap.keySet())
                .peek(detail -> detail.updateAuditQuantityMobile(context, requestMap.get(detail.getId()))).toList();
        return invAuditDetailRepo.saveAll(details);
    }

    @Transactional(readOnly = true)
    public Page<ItemAuditDetailMobileResponse> getBySearch(RequestContext context,
                                                           Long auditId,
                                                           InvAuditDetailMobileFilter search,
                                                           Pageable pageable) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.getBySearchMobile(context.getCompanyId(), auditId, search.getLotCode(), pageable);
    }

    @Transactional
    public void cancelAuditItem(RequestContext context, Map<String, Set<Long>> payload) {
        Set<Long> ids = payload.get("ids");
        invAuditDetailRepo.cancelAudit(context.getCompanyId(), ApplicationConstants.AuditState.INIT.name(), ids);
    }

    @Transactional
    public void cancelRequest(RequestContext context, Integer status, WorkflowMobileRequest request) {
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
            return;
        }

        String entityName = StringUtils.toEntityName(InvAudit.class);
        workflowService.cancelRequest(context, entity.getId(), entityName, null);
        entity.setStatus(processStatus);
        invAuditRepo.save(entity);

    }

    @Transactional
    public void startRequest(RequestContext context, Long id) {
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

        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(entity).getMap());
        workflowService.startRequest(context, entity.getId(), entityName, "AUDIT", entity.getName(), variables);

        entity.setStatus(ApplicationConstants.STATUS_PENDING);
        invAuditRepo.save(entity);
    }

    @Transactional
    public void createAuditDetail(RequestContext context, AuditDetailMobileRequest request) {
        InvAudit invAudit = invAuditRepo.findByIdAndCompanyId(request.getAuditId(), context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        if (request.isAllWarehouse()) {
            createAuditDetailsFromLotMasters(context, invAudit);
        } else {
            Long warehouseId = request.getWarehouseId();
            List<LotMaster> lotMasters;
            try (Stream<LotMaster> stream = lotService.findByIdsMobile(context, request.getLots())) {
                lotMasters = stream.filter(lot -> warehouseId.equals(lot.getWarehouseId())).toList();
            }
            createAuditDetailsFromLotMasters(context, invAudit, lotMasters);
        }
    }

    public String generateCode(RequestContext context) {
        return supportService.generateCode(context, ApplicationConstants.EntityType.inv_audit, null, null);
    }

    public InvAudit findByIdEntity(RequestContext context, Long id) {
        InvAudit invAudit = invAuditRepo.findById(id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.lot_not_found));

        if (!invAudit.getCompanyId().equals(context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }

        return invAudit;
    }

    private void validateRequest(InvAuditMobileRequest request) {
        if (request.getFromDate() != null && request.getToDate() != null &&
                request.getFromDate().isAfter(request.getToDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
    }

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

    public void createAuditDetailsFromLotMasters(RequestContext context,
                                                 InvAudit invAudit,
                                                 List<LotMaster> lotMasters) {
        log.info("Tạo InvAuditDetail từ LotMaster cho siteId: {} và warehouseId: {}",
                invAudit.getSiteId(), invAudit.getWarehouseId());
        if (lotMasters.isEmpty()) {
            log.warn("Không tìm thấy LotMaster nào cho siteId: {} và warehouseId: {}",
                    invAudit.getSiteId(), invAudit.getWarehouseId());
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

}
