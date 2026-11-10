package com.xdp.inv.mobile.service;

import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.dto.response.InvAuditInvolveResponse;
import com.xdp.inv.dto.response.InvAuditDetailResponse;
import com.xdp.inv.dto.search.InvAuditDetailSearch;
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
import com.xdp.inv.service.InvAuditService;
import com.xdp.inv.integration.MdInventoryCatalog.CatalogReferences;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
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

    final SupportService supportService;
    final InvAuditService invAuditService;
    final com.xdp.inv.service.support.AuditStorageValidator auditStorageValidator;

    @Transactional
    public InvAuditCreateMobileResponse create(RequestContext context, InvAuditMobileRequest request) {
        request.setCode(generateCode(context));

        if (invAuditRepo.existsByCodeAndCompanyId(request.getCode(), context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
        }

        // Validate dữ liệu
        validateRequest(request);
        var storage = auditStorageValidator.resolve(context, request.getSiteCode(), request.getSiteId(),
                request.getWarehouseCode(), request.getWarehouseId(), request.getLocationCode(), request.getLocationId());
        request.setSiteId(storage.siteId()); request.setWarehouseId(storage.warehouseId()); request.setLocationId(storage.locationId());
        InvAudit invAudit = InvAudit.of(context, request);
        invAudit = invAuditRepo.save(invAudit);

        return InvAuditCreateMobileResponse.of(invAudit);
    }

    @Transactional
    public InvAuditUpdateMobileResponse update(RequestContext context, Long id, InvAuditMobileRequest request) {
        log.info("Cập nhật invAudit với id: {}", id);
        InvAudit existing = invAuditService.findLockedEditableAudit(context, id);
        if (!existing.getCode().equals(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_not_update);
        }
        // Validate dữ liệu
        validateRequest(request);
        var storage = auditStorageValidator.resolve(context, request.getSiteCode(), request.getSiteId(),
                request.getWarehouseCode(), request.getWarehouseId(), request.getLocationCode(), request.getLocationId());
        request.setSiteId(storage.siteId()); request.setWarehouseId(storage.warehouseId()); request.setLocationId(storage.locationId());
        invAuditService.validateScopeChange(context, existing, request.getSiteId(), request.getWarehouseId(), request.getLocationId());
        existing.update(context, request);
        existing = invAuditRepo.save(existing);
        // Không lưu Involve kiểm kê; trường response cũ giữ map rỗng để tương thích UI.
        Map<String, Map<String, Map<String, Object>>> involve = Map.of();
        return InvAuditUpdateMobileResponse.of(existing, involve);
    }

    /*@Transactional(readOnly = true)
    public InvAuditInvolveMobileResponse findById(RequestContext context, Long id) {
        log.info("Tìm invAudit với id: {}", id);
        InvAudit invAudit = invAuditRepo.findByIdAndCompanyId(id, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        Map<String, Map<String, Object>> involves = Map.of();
        return InvAuditInvolveMobileResponse.of(invAudit, involves);
    }*/

    @Transactional(readOnly = true)
    public InvAuditInvolveResponse findById(RequestContext context, Long id) {
        return invAuditService.findById(context, id);
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: caller cũ lấy quyền/danh mục từ Kho, giữ để đối chiếu.
    public Page<InvAuditMobileResponse> search(RequestContext context, InvAuditMobileFilter search, Pageable pageable) {
        log.info("Tìm kiếm invAudit với điều kiện: {}", search);
        if (search.getStatusWork() == -1) {
            return invAuditRepo.searchMobile(
                    context.getCompanyId(), context.getRequester(),
                    search.getSiteId(),
                    search.getWarehouseId(), search.getLocationId(),
                    search.getFromDate(), search.getToDate(),
                    search.getStatus(), search.getKeyword(), pageable
            );
        }
        return invAuditRepo.searchWithTaskMobile(
                context.getCompanyId(), context.getRequester(),
                search.getSiteId(),
                search.getWarehouseId(), search.getLocationId(),
                search.getFromDate(), search.getToDate(),
                search.getStatus(), search.getStatusWork(), search.getKeyword(), pageable
        );
    }
     */
    public Page<InvAuditMobileResponse> search(RequestContext context, InvAuditMobileFilter search, Pageable pageable) {
        CatalogReferences references = invAuditService.catalogReferences(context, search.getSiteId(), search.getWarehouseId(),
                search.getLocationId(), search.getStatus(), search.getFromDate(), search.getToDate());
        Set<Long> keywordSites = invAuditService.keywordSiteIds(references, search.getKeyword());
        Set<Long> keywordWarehouses = invAuditService.keywordWarehouseIds(references, search.getKeyword());
        Page<InvAuditMobileResponse> page;
        if (search.getStatusWork() == -1) {
            page = invAuditRepo.searchMobile(context.getCompanyId(), context.getRequester(),
                    invAuditService.readableSiteIds(context, references), search.getSiteId(), search.getWarehouseId(),
                    search.getLocationId(), search.getFromDate(), search.getToDate(), search.getStatus(),
                    search.getKeyword(), keywordSites, keywordWarehouses, pageable);
        } else {
            page = invAuditRepo.searchWithTaskMobile(context.getCompanyId(), context.getRequester(),
                    search.getSiteId(), search.getWarehouseId(), search.getLocationId(), search.getFromDate(), search.getToDate(),
                    search.getStatus(), search.getStatusWork(), search.getKeyword(), keywordSites, keywordWarehouses, pageable);
        }
        return invAuditService.enrichCatalogPage(context, page, references, InvAuditMobileResponse.class);
    }

    @Transactional(readOnly = true)
    public List<ItemAuditDetailMobileResponse> getByList(RequestContext context,
                                                         Long auditId,
                                                         InvAuditDetailMobileFilter search) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        InvAuditDetailSearch filter = InvAuditDetailSearch.builder().lotCode(search.getLotCode()).build();
        return invAuditService.projectDetails(invAuditService.loadCatalogDetails(context, auditId, "#", filter),
                ItemAuditDetailMobileResponse.class);
    }

    @Transactional
    public List<InvAuditDetail> updateAuditQuantity(RequestContext context, List<AuditQuantityMobileRequest> requests) {
        // Mobile dung cung guard bat bien nguon va khoa Redis cua Web.
        if (requests == null) throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        return invAuditService.updateAuditQuantity(context, requests.stream().map(request -> request == null ? null
                : new AuditQuantityRequest(request.getId(), request.getQuantity(), request.getReason())).toList());
    }

    @Transactional(readOnly = true)
    public Page<ItemAuditDetailMobileResponse> getBySearch(RequestContext context,
                                                           Long auditId,
                                                           InvAuditDetailMobileFilter search,
                                                           Pageable pageable) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        InvAuditDetailSearch filter = InvAuditDetailSearch.builder().lotCode(search.getLotCode()).build();
        Page<InvAuditDetailResponse> page = invAuditService.detailPage(
                invAuditService.loadCatalogDetails(context, auditId, "#", filter), pageable);
        page.forEach(row -> {
            // Giữ projection mobile search cũ: các trường này chỉ có trên đầu list.
            row.setAuditId(null);
            row.setAuditQuantity(null);
            row.setDiscrepancy(null);
            row.setItemCode(null);
            row.setState(null);
        });
        return new PageImpl<>(
                invAuditService.projectDetails(page.getContent(), ItemAuditDetailMobileResponse.class),
                pageable, page.getTotalElements());
    }

    @Transactional
    public void cancelAuditItem(RequestContext context, Map<String, Set<Long>> payload) {
        invAuditService.cancelAuditItem(context, payload);
    }

    @Transactional
    public void cancelRequest(RequestContext context, Integer status, WorkflowMobileRequest request) {
        invAuditService.cancelRequest(context, status, WorkflowRequest.builder().rootId(request.getRootId()).build());
    }

    @Transactional
    public void startRequest(RequestContext context, Long id) {
        invAuditService.startRequest(context, id);
    }

    @Transactional
    public void createAuditDetail(RequestContext context, AuditDetailMobileRequest request) {
        if (request == null || request.getAuditId() == null || request.getAuditId() <= 0
                || (!request.isAllWarehouse() && (request.getWarehouseId() == null
                || request.getWarehouseId() <= 0 || request.getLots() == null
                || request.getLots().isEmpty() || request.getLots().stream().anyMatch(id -> id == null || id <= 0)))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        InvAudit invAudit = invAuditService.findLockedEditableAudit(context, request.getAuditId());
        if (request.isAllWarehouse()) {
            createAuditDetailsFromLotMasters(context, invAudit);
        } else {
            Long warehouseId = request.getWarehouseId();
            List<LotMaster> lotMasters;
            try (Stream<LotMaster> stream = lotService.findByIdsMobile(context, request.getLots())) {
                lotMasters = stream.toList();
                if (!Objects.equals(warehouseId, invAudit.getWarehouseId()) || request.getLots() == null
                        || lotMasters.size() != request.getLots().size()) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
                }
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
                invAudit.getWarehouseId(), invAudit.getLocationId(), invAudit.getId()
        );
        createAuditDetailsFromLotMasters(context, invAudit, lotMasters);
    }

    @Transactional
    public void createAuditDetailsFromLotMasters(RequestContext context,
                                                 InvAudit invAudit,
                                                 List<LotMaster> lotMasters) {
        invAuditService.createAuditDetailsFromLotMasters(context, invAudit, lotMasters);
    }

}
