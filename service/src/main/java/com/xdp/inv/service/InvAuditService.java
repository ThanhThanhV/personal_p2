package com.xdp.inv.service;

import com.xdp.inv.dto.request.AuditDetailRequest;
import com.xdp.inv.dto.request.AuditQuantityRequest;
import com.xdp.inv.dto.request.InvAuditRequest;
import com.xdp.inv.dto.response.InvAuditInvolveResponse;
import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.dto.response.InvAuditDetailResponse;
import java.util.ArrayList;
import java.util.Comparator;
import com.xdp.inv.dto.response.ItemAuditDetail;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.dto.search.InvAuditDetailSearch;
import com.xdp.inv.dto.search.InvAuditSearch;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.integration.MdInventoryCatalog.CatalogReferences;
import org.springframework.beans.BeanUtils;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.data.projection.ProjectionFactory;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import org.springframework.data.domain.PageImpl;
import java.time.Instant;
import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.InvAuditDetail;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.support.AuditStorageValidator;
import com.xdp.inv.service.support.AuditStorageValidator.Storage;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.service.workflow.inv_audit.InvAuditScopeValidator;
import com.xdp.inv.service.workflow.inv_audit.InvAuditWorkflowHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RegisterReflectionForBinding({InvAuditInvolveResponse.class, InvAuditDetailResponse.class})
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvAuditService {

    final InvAuditWorkflowHandler auditWorkflowHandler;
    final InvAuditScopeValidator scopeValidator;
    final InvAuditRepo invAuditRepo;
    final InvAuditDetailRepo invAuditDetailRepo;
    final LotMasterRepo lotMasterRepo;
    final MdInventoryCatalog mdCatalog;
    private final ProjectionFactory catalogProjectionFactory = new SpelAwareProxyProjectionFactory();

    final LotService lotService;


    final SupportService supportService;
    final EntityReferenceResolver entityReferenceResolver;
    // final WorkflowConfigService workflowConfigService;
    final RedisLockService redisLockService;
    final AuditStorageValidator auditStorageValidator;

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

        return invAudit;
    }

    @Transactional
    public void createAuditDetail(RequestContext context, AuditDetailRequest request) {
        if (request == null || request.getAuditId() == null || request.getAuditId() <= 0
                || (!request.isAllWarehouse() && (request.getWarehouseCode() == null
                || request.getWarehouseCode().isBlank() || request.getLots() == null
                || request.getLots().isEmpty() ||
                request.getLots().stream().anyMatch(code -> code == null || code.isBlank())))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        InvAudit invAudit = findLockedEditableAudit(context, request.getAuditId());
        if (request.isAllWarehouse()) {
            createAuditDetailsFromLotMasters(context, invAudit);
        } else {
            WarehouseDTO warehouse = mdCatalog.warehousesByCodes(context, Set.of(request.getWarehouseCode()))
                    .get(request.getWarehouseCode());
            if (warehouse == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_found_warehouse);
            }
            Long warehouseId = warehouse.getId();
            if (!Objects.equals(warehouseId, invAudit.getWarehouseId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
            }
            List<LotMaster> lotMasters;
            try (Stream<LotMaster> stream = lotService.findByCodes(context, request.getLots())) {
                lotMasters = stream.toList();
                if (request.getLots() == null || request.getLots().isEmpty()
                        || lotMasters.size() != request.getLots().size()
                        || lotMasters.stream().map(LotMaster::getCode).collect(Collectors.toSet()).size() !=
                        request.getLots().size()) {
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
    public void createAuditDetailsFromLotMasters(RequestContext context, InvAudit invAudit,
                                                 List<LotMaster> lotMasters) {
        invAudit = findLockedEditableAudit(context, invAudit.getId());
        if (invAudit.getLocationId() != null) {
            auditStorageValidator.resolve(context, null, invAudit.getSiteId(), null, invAudit.getWarehouseId(), null,
                    invAudit.getLocationId());
        }
        log.info("Tạo InvAuditDetail từ LotMaster cho siteId: {} và warehouseId: {}", invAudit.getSiteId(),
                invAudit.getWarehouseId());
        if (lotMasters == null || lotMasters.isEmpty()) {
            log.warn("Không tìm thấy LotMaster nào cho siteId: {} và warehouseId: {}", invAudit.getSiteId(),
                    invAudit.getWarehouseId());
            return;
        }
        log.info("Tìm thấy {} LotMaster để tạo InvAuditDetail", lotMasters.size());
        // Tạo InvAuditDetail cho mỗi LotMaster
        scopeValidator.validateLotScope(invAudit, lotMasters);
        scopeValidator.validateSelectedItems(context, invAudit, lotMasters);
        // Giữ retry theo lô, đồng thời chặn hàng hóa trùng bucket với detail đã lưu từ lần trước.
        lotMasters = scopeValidator.selectNewLots(context, invAudit, lotMasters);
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
        Map<String, Map<String, Object>> involves = Map.of();
        SiteDTO site = mdCatalog.sitesByIds(context, Set.of(invAudit.getSiteId())).get(invAudit.getSiteId());
        WarehouseDTO warehouse = mdCatalog.warehousesByIds(context, Set.of(invAudit.getWarehouseId()))
                .get(invAudit.getWarehouseId());
        if (site == null || warehouse == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found);
        }
        InvAuditInvolveResponse response = InvAuditInvolveResponse.of(
                invAudit, warehouse.getCode(), site.getCode(), involves);
        if (invAudit.getLocationId() != null) {
            WarehouseLocationDTO location = mdCatalog.locationsByIds(context, Set.of(invAudit.getLocationId()))
                    .get(invAudit.getLocationId());
            if (location == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
            }
            response.setLocationCode(location.getCode());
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
    /** Giai đoạn 2: caller cũ lấy quyền/danh mục từ Kho, giữ để đối chiếu.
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
     */
    public Page<InvAuditResponse> search(RequestContext context, InvAuditSearch search, Pageable pageable) {
        entityReferenceResolver.resolve(context, search);
        CatalogReferences references = catalogReferences(context, search.getSiteId(), search.getWarehouseId(),
                search.getLocationId(), search.getStatus(), search.getFromDate(), search.getToDate());
        Page<InvAuditResponse> page;
        if (search.getStatusWork() == -1) {
            page = invAuditRepo.search(context.getCompanyId(), context.getRequester(),
                    readableSiteIds(context, references), search.getCode(), search.getSiteId(), search.getWarehouseId(),
                    search.getLocationId(), search.getPeriod(), search.getFromDate(), search.getToDate(),
                    search.getCreators(), search.getStatus(), pageable);
        } else {
            page = invAuditRepo.searchWithTask(context.getCompanyId(), context.getRequester(), search.getCode(),
                    search.getSiteId(), search.getWarehouseId(), search.getLocationId(), search.getPeriod(),
                    search.getFromDate(), search.getToDate(), search.getCreators(), search.getStatus(), search.getStatusWork(), pageable);
        }
        return enrichCatalogPage(context, page, references, InvAuditResponse.class);
    }

    /** Giai đoạn 2: caller cũ lấy quyền/danh mục từ Kho, giữ để đối chiếu.
    public TaskCountResponse countTask(RequestContext context) {
        return invAuditRepo.countTaskSummary(context.getCompanyId(), context.getRequester());
    }
     */
    public TaskCountResponse countTask(RequestContext context) {
        Set<Long> siteIds = invAuditRepo.findSiteIdsByCompany(context.getCompanyId());
        Set<Long> readable = mdCatalog.readAllSiteIds(context, mdCatalog.sitesByIds(context, siteIds));
        return invAuditRepo.countTaskSummary(context.getCompanyId(), context.getRequester(), readable);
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
        Storage storage = auditStorageValidator.resolve(context, request.getSiteCode(), request.getSiteId(),
                request.getWarehouseCode(), request.getWarehouseId(), request.getLocationCode(),
                request.getLocationId());
        request.setSiteId(storage.siteId());
        request.setWarehouseId(storage.warehouseId());
        request.setLocationId(storage.locationId());
    }

    /**
     * Cập nhật số lượng kiểm kê cho một InvAuditDetail
     */
    @Transactional
    public List<InvAuditDetail> updateAuditQuantity(RequestContext context, List<AuditQuantityRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        Map<Long, AuditQuantityRequest> requestMap = new LinkedHashMap<>();
        for (AuditQuantityRequest request : requests) {
            if (request == null || request.getId() == null || request.getQuantity() == null
                    || request.getQuantity().signum() < 0 || requestMap.putIfAbsent(request.getId(), request) != null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
        }
        List<InvAuditDetail> details = lockEditableDetails(context, requestMap.keySet(), true);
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
            if (storedQuantity.precision() <= 38 && discrepancy.precision() <= 38) {
                return storedQuantity;
            }
        } catch (ArithmeticException ignored) {
            // Du lieu khong the bieu dien chinh xac o scale cua cot.
        }
        throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_count_quantity,
                detail.getId(), quantity);
    }

    @Transactional
    public void cancelAuditItem(RequestContext context, Map<String, Set<Long>> payload) {
        Set<Long> ids = payload == null ? null : payload.get("ids");
        List<InvAuditDetail> rows = lockEditableDetails(context, ids, false);
        if (rows.stream().anyMatch(row -> !ApplicationConstants.AuditState.INIT.name().equals(row.getState()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        if (invAuditDetailRepo.cancelAudit(context.getCompanyId(), ApplicationConstants.AuditState.INIT.name(), ids) !=
                ids.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
    }

    /**
     * Lấy danh sách InvAuditDetail theo auditId
     */
    @Transactional(readOnly = true)
    /** Giai đoạn 2: caller query danh mục cũ, giữ để đối chiếu.
    public Page<ItemAuditDetail> getBySearch(RequestContext context, Long auditId, InvAuditDetailSearch search,
                                             Pageable pageable) {
        if (search == null) {
            search = new InvAuditDetailSearch();
        }
        search.validateFilters();
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.getBySearch(context.getCompanyId(), auditId, search, pageable);
    }
     */
    public Page<ItemAuditDetail> getBySearch(RequestContext context, Long auditId, InvAuditDetailSearch search, Pageable pageable) {
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        List<InvAuditDetailResponse> rows = loadCatalogDetails(context, auditId, "#", search);
        return detailPage(projectDetails(rows, ItemAuditDetail.class), pageable);
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: caller query danh mục cũ, giữ để đối chiếu.
    public Page<ItemAuditDetail> search(RequestContext context, String auditCode, InvAuditDetailSearch search,
                                        Pageable pageable) {
        if (search == null) {
            search = new InvAuditDetailSearch();
        }
        search.validateFilters();
        return invAuditDetailRepo.search(context.getCompanyId(), auditCode, search, pageable);
    }
     */
    public Page<ItemAuditDetail> search(RequestContext context, String auditCode, InvAuditDetailSearch search, Pageable pageable) {
        List<InvAuditDetailResponse> rows = loadCatalogDetails(context, -1L, auditCode, search);
        return detailPage(projectDetails(rows, ItemAuditDetail.class), pageable);
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: caller query danh mục cũ, giữ để đối chiếu.
    public List<ItemAuditDetail> getByList(RequestContext context, Long auditId, InvAuditDetailSearch search) {
        if (search == null) {
            search = new InvAuditDetailSearch();
        }
        search.validateFilters();
        log.info("Lấy danh sách InvAuditDetail cho auditId: {}", auditId);
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return invAuditDetailRepo.getByList(context.getCompanyId(), auditId, search).toList();
    }
     */
    public List<ItemAuditDetail> getByList(RequestContext context, Long auditId, InvAuditDetailSearch search) {
        invAuditRepo.findByIdAndCompanyId(auditId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.not_found));
        return projectDetails(loadCatalogDetails(context, auditId, "#", search), ItemAuditDetail.class);
    }

    public InvAudit startRequest(RequestContext context, Long id) {
        return auditWorkflowHandler.start(context, id);
    }

    public InvAudit cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        return auditWorkflowHandler.cancel(context, status, request);
    }

    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        auditWorkflowHandler.finish(context, status, request);
    }

    public void updateAudit(RequestContext context, boolean updateAudit, WorkflowRequest request) {
        auditWorkflowHandler.updateAudit(context, updateAudit, request);
    }

    @Transactional(readOnly = true)
    public Long countPending(RequestContext context) {
        return invAuditRepo.countPending(context.getCompanyId(), context.getRequester());
    }

    public String generateCode(RequestContext context) {
        return supportService.generateCode(context, ApplicationConstants.EntityType.inv_audit, null, null);
    }

    /**
     * Nguon da duyet bat bien; lay khoa truoc khi doc de dong bo voi writer ADJ.
     */
    @Transactional
    public InvAudit findLockedEditableAudit(RequestContext context, Long id) {
        redisLockService.acquireTransactionLock(RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id));
        auditStorageValidator.validatePricingScope(context);
        InvAudit audit = invAuditRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvAudit.class, id));
        if (!Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING).contains(audit.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        return audit;
    }

    /**
     * Pham vi khong duoc doi khi detail da luu vi available/gia la snapshot theo bucket cu.
     */
    public void validateScopeChange(RequestContext context, InvAudit existing, Long siteId, Long warehouseId,
                                    Long locationId) {
        scopeValidator.validateStoredItemStorage(context, Set.of(existing.getId()));
        if ((!Objects.equals(existing.getSiteId(), siteId) || !Objects.equals(existing.getWarehouseId(), warehouseId)
                || !Objects.equals(existing.getLocationId(), locationId))
                && invAuditDetailRepo.existsByCompanyIdAndAuditId(context.getCompanyId(), existing.getId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_audit_validate_storage);
        }
    }

    /**
     * Doc ID audit truoc de lay khoa, sau do moi tai entity detail; tranh dung entity cu khi cho khoa.
     */
    private List<InvAuditDetail> lockEditableDetails(
            RequestContext context, Set<Long> ids, boolean validateItemStorage) {
        if (ids == null || ids.isEmpty() || ids.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        Set<Long> auditIds = new HashSet<>(invAuditDetailRepo.findAuditIdsByDetailIds(context.getCompanyId(), ids));
        if (auditIds.isEmpty() || auditIds.contains(null)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_found);
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(auditIds.stream()
                .map(id -> RedisLockService.LockKeyBuilder.audit(context.getCompanyId(), id)).sorted().toList());
        if (validateItemStorage) {
            // Đọc lại cấu hình sau khi có khóa; nhánh hủy dòng không tạo/cập nhật tồn nên giữ lifecycle cũ.
            auditStorageValidator.validatePricingScope(context);
        }
        List<InvAuditDetail> rows;
        try (Stream<InvAuditDetail> stream = invAuditDetailRepo.findByCompanyIdAndIdIn(context.getCompanyId(), ids)) {
            rows = stream.toList();
        }
        if (rows.size() != ids.size() || rows.stream().anyMatch(row -> !auditIds.contains(row.getAuditId()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        List<InvAudit> audits = invAuditRepo.findByCompanyIdAndIdIn(context.getCompanyId(), auditIds);
        if (audits.size() != auditIds.size() || audits.stream().anyMatch(audit ->
                !Set.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING)
                        .contains(audit.getStatus()))) {
            throw new BusinessException(ApplicationConstants.ValidationCode.not_change_record);
        }
        if (validateItemStorage) {
            scopeValidator.validateStoredItemStorage(context, auditIds);
        }
        return rows;
    }


    public CatalogReferences catalogReferences(RequestContext context, Long siteId, Long warehouseId,
            Long locationId, Integer status, Instant fromDate, Instant toDate) {
        return mdCatalog.references(context, invAuditRepo.findCatalogDimensions(context.getCompanyId(),
                siteId, warehouseId, locationId, status, fromDate, toDate));
    }

    public Set<Long> readableSiteIds(RequestContext context, CatalogReferences references) {
        return mdCatalog.readAllSiteIds(context, references.getSites());
    }

    public Set<Long> keywordSiteIds(CatalogReferences references, String keyword) {
        Set<Long> result = new HashSet<>();
        if (!mdCatalog.unfilteredText(keyword)) {
            for (SiteDTO site : references.getSites().values()) {
                if (mdCatalog.sqlContainsCaseSensitive(site.getCode(), keyword)) result.add(site.getId());
            }
        }
        return result.isEmpty() ? Set.of(-2L) : result;
    }

    public Set<Long> keywordWarehouseIds(CatalogReferences references, String keyword) {
        Set<Long> result = new HashSet<>();
        if (!mdCatalog.unfilteredText(keyword)) {
            for (WarehouseDTO warehouse : references.getWarehouses().values()) {
                if (mdCatalog.sqlContainsCaseSensitive(warehouse.getCode(), keyword)) result.add(warehouse.getId());
            }
        }
        return result.isEmpty() ? Set.of(-2L) : result;
    }

    /** Map trên DTO đang có rồi dựng đúng projection public; không thêm DTO riêng cho từng đầu mobile/web. */
    public <T> Page<T> enrichCatalogPage(RequestContext context, Page<T> page, CatalogReferences references, Class<T> type) {
        List<InvAuditInvolveResponse> rows = page.stream()
                .map(raw -> {
                    InvAuditInvolveResponse row = new InvAuditInvolveResponse();
                    BeanUtils.copyProperties(raw, row);
                    return row;
                }).toList();
        mdCatalog.enrichWithReferences(context, rows, references);
        List<T> projected = rows.stream().map(row -> catalogProjectionFactory.createProjection(type, row)).toList();
        return new PageImpl<>(projected, page.getPageable(), page.getTotalElements());
    }

    public List<InvAuditDetailResponse> loadCatalogDetails(RequestContext context, Long auditId,
            String auditCode, InvAuditDetailSearch input) {
        InvAuditDetailSearch search = input == null ? new InvAuditDetailSearch() : input;
        search.validateFilters();
        List<InvAuditDetailResponse> candidates;
        try (Stream<InvAuditDetailResponse> stream = invAuditDetailRepo.streamCatalogCandidates(context.getCompanyId(),
                auditId, auditCode, search.getState(), search.getStatus(), search.getLotId(), search.getLotCode())) {
            candidates = stream.toList();
        }
        CatalogReferences references = mdCatalog.references(context, candidates.stream()
                .map(row -> new Object[]{row.getItemId(), row.getSiteId(), row.getWarehouseId(), row.getLocationId()}).toList());
        mdCatalog.enrichWithReferences(context, candidates, references);
        List<InvAuditDetailResponse> rows = new ArrayList<>();
        for (InvAuditDetailResponse row : candidates) {
            SiteDTO site = row.getSiteId() == null ? null : references.getSites().get(row.getSiteId());
            WarehouseDTO warehouse = row.getWarehouseId() == null ? null : references.getWarehouses().get(row.getWarehouseId());
            WarehouseLocationDTO location = row.getLocationId() == null ? null : references.getLocations().get(row.getLocationId());
            boolean validWarehouse = warehouse != null && Objects.equals(warehouse.getSiteId(), row.getSiteId());
            boolean validLocation = location != null && Objects.equals(location.getWarehouseId(), row.getWarehouseId());
            if (!validWarehouse) { row.setWarehouseCode(null); row.setWarehouseName(null); }
            if (!validLocation) { row.setLocationCode(null); row.setLocationName(null); }
            if ("WAREHOUSE".equals(search.getStorageScope()) && (row.getLotId() == null || row.getLocationId() != null)) continue;
            if ("LOCATION".equals(search.getStorageScope())
                    && (row.getLocationId() == null || site == null || !validWarehouse || !validLocation)) continue;
            if (!dimensionMatches(search.getSiteId(), search.getSiteCode(), row.getSiteId(), row.getSiteCode())) continue;
            if (!dimensionMatches(search.getWarehouseId(), search.getWarehouseCode(), row.getWarehouseId(), row.getWarehouseCode())) continue;
            if (!dimensionMatches(search.getLocationId(), search.getLocationCode(), row.getLocationId(), row.getLocationCode())) continue;
            if (search.getItemId() > 0 && !search.getItemId().equals(row.getItemId())) continue;
            if (search.getItemId() <= 0 && !"#".equals(search.getItemCode())
                    && !mdCatalog.sqlContainsCaseSensitive(row.getItemCode(), search.getItemCode())) continue;
            if (!"#".equals(search.getKeyword()) && !mdCatalog.sqlContains(row.getItemCode(), search.getKeyword())
                    && !mdCatalog.sqlContains(row.getItemName(), search.getKeyword())
                    && !mdCatalog.sqlContains(row.getLotCode(), search.getKeyword())) continue;
            rows.add(row);
        }
        rows.sort(Comparator.comparing(InvAuditDetailResponse::getItemCode, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(InvAuditDetailResponse::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        return rows;
    }

    private boolean dimensionMatches(Long requestedId, String requestedCode, Long id, String code) {
        return requestedId > 0 ? requestedId.equals(id) : "#".equals(requestedCode) || requestedCode.equals(code);
    }

    public <T> List<T> projectDetails(List<InvAuditDetailResponse> rows, Class<T> type) {
        return rows.stream().map(row -> catalogProjectionFactory.createProjection(type, row)).toList();
    }

    public <T> Page<T> detailPage(List<T> rows, Pageable pageable) {
        if (pageable.isUnpaged()) return new PageImpl<>(rows);
        int start = (int) Math.min(pageable.getOffset(), rows.size());
        int end = (int) Math.min((long) start + pageable.getPageSize(), rows.size());
        return new PageImpl<>(rows.subList(start, end), pageable, rows.size());
    }
}
