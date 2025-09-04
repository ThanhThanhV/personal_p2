package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.AuditDetailRequest;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.dto.request.InvAuditRequest;
import com.xdp.inv.dto.response.InvAuditInvolveResponse;
import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.dto.response.ItemAuditDetail;
import com.xdp.inv.dto.search.InvAuditDetailSearch;
import com.xdp.inv.dto.search.InvAuditSearch;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.model.Involve;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.repository.LotDetailRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class InvAuditService {

    private final InvAuditRepo invAuditRepo;
    private final InvAuditDetailRepo invAuditDetailRepo;
    private final InvolveService involveService;
    private final LotMasterRepo lotMasterRepo;
    private final LotService lotService;

    /**
     * Tạo mới invAudit
     */
    @Transactional
    public InvAudit create(RequestContext context, InvAuditRequest request) {
        log.info("Tạo mới invAudit với code: {}", request.getCode());
        // Kiểm tra code đã tồn tại chưa
        if (invAuditRepo.existsByCodeAndCompanyId(request.getCode(), context.getCompanyId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
        }
        // Validate dữ liệu
        validateRequest(request);
        InvAudit invAudit = InvAudit.of(context, request);
        invAudit = invAuditRepo.save(invAudit);
        // Tạo InvAuditDetail từ LotMaster dựa vào siteId và warehouseId
//        createAuditDetailsFromLotMasters(context, invAudit);
        involveService.createInvolve(context, invAudit.getId(), request.getInvolves());
        return invAudit;
    }

    @Transactional
    public void createAuditDetail(RequestContext context, AuditDetailRequest request) {
        InvAudit invAudit = invAuditRepo.findByIdAndCompanyId(request.getAuditId(), context.getCompanyId()).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        if (request.isAllWarehouse()) {
            createAuditDetailsFromLotMasters(context, invAudit);
        } else {
            List<LotMaster> lotMasters = lotService.getLotByIds(context, request.getWarehouseId(), request.getLots());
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
        List<LotMaster> lotMasters = lotMasterRepo.findByCompanyIdAndSiteIdAndWarehouseId(
                context.getCompanyId(),
                invAudit.getSiteId(),
                invAudit.getWarehouseId()
        );
        createAuditDetailsFromLotMasters(context, invAudit, lotMasters);
    }

    /**
     * Tạo InvAuditDetail từ LotMaster dựa vào siteId và warehouseId
     */
    public void createAuditDetailsFromLotMasters(RequestContext context, InvAudit invAudit, List<LotMaster> lotMasters) {
        log.info("Tạo InvAuditDetail từ LotMaster cho siteId: {} và warehouseId: {}", invAudit.getSiteId(), invAudit.getWarehouseId());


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
        existing.updateFromRequest(context, request);
        existing = invAuditRepo.save(existing);
        involveService.updateInvolve(context, existing.getId(), request.getInvolves());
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
        Set<Involve> involves = involveService.findById(context, invAudit.getId());
        return InvAuditInvolveResponse.of(invAudit, Involve.toMap(involves));
    }

    /**
     * Tìm kiếm invAudit với phân trang
     */
    @Transactional(readOnly = true)
    public Page<InvAuditResponse> search(RequestContext context, InvAuditSearch search, Pageable pageable) {
        log.info("Tìm kiếm invAudit với điều kiện: {}", search);
        return invAuditRepo.search(
                context.getCompanyId(),
                search.getCode(), search.getPeriod(),
                search.getFromDate(), search.getToDate(),
                search.getStatus(), pageable
        );
    }

    /**
     * Tìm invAudit entity theo ID (dùng nội bộ)
     */
    private InvAudit findByIdEntity(RequestContext context, Long id) {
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

        if (request.getName() == null || request.getName().trim().isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_name_required);
        }

        if (request.getFromDate() != null && request.getToDate() != null &&
                request.getFromDate().after(request.getToDate())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
    }

    /**
     * Cập nhật số lượng kiểm kê cho một InvAuditDetail
     */
    @Transactional
    public List<InvAuditDetail> updateAuditQuantity(RequestContext context, List<AuditQuantityRequest> requests) {
        log.info("Cập nhật số lượng kiểm kê cho auditDetailIds với số lượng: {}", requests.size());
        Map<Long, AuditQuantityRequest> requestMap = requests.stream().collect(Collectors.toMap(AuditQuantityRequest::getAuditId, item -> item));
        List<InvAuditDetail> details = invAuditDetailRepo.findByCompanyIdAndAuditIdIn(context.getCompanyId(), requestMap.keySet()).map(detail -> {
            detail.updateAuditQuantity(context, requestMap.get(detail.getId()));
            return detail;
        }).toList();
        return invAuditDetailRepo.saveAll(details);
    }

    @Transactional
    public void cancelAuditItem(RequestContext context, List<AuditQuantityRequest> requests) {
        log.info("Cập nhật số lượng kiểm kê cho auditDetailIds với số lượng: {}", requests.size());
        Map<Long, AuditQuantityRequest> requestMap = requests.stream().collect(Collectors.toMap(AuditQuantityRequest::getAuditId, item -> item));
        invAuditDetailRepo.cancelAudit(context.getCompanyId(), ApplicationConstants.AuditState.INIT.name(), requestMap.keySet());
    }

    /**
     * Lấy danh sách InvAuditDetail theo auditId
     */
    @Transactional(readOnly = true)
    public Page<ItemAuditDetail> getAuditDetails(RequestContext context, Long auditId, InvAuditDetailSearch search, Pageable pageable) {
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        InvAudit invAudit = invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId()).orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.findByCompanyIdAndAuditId(context.getCompanyId(), auditId, search.getKeyword(), search.getState(), search.getStatus(), pageable);
    }


}
