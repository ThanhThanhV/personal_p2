package com.xdp.inv.service;

import com.xdp.inv.dto.response.WarehouseFlatNode;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.custom.WarehouseCustomRepo;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.utils.MapUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseReferenceDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.WarehouseReferenceSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CommonUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseService {

    final WarehouseRepo repo;

    final WarehouseCustomRepo customRepo;

    final SiteService siteService;

    final InvolveService involveService;

    final WarehouseClient warehouseClient;

    final WarehouseLocationRepo warehouseLocationRepo;
    final EntityReferenceResolver entityReferenceResolver;

    @Transactional(readOnly = true)
    public List<WarehouseReferenceDTO> listBySitesAndLocations(
            RequestContext context, WarehouseReferenceSearch request
    ) {
        return findWarehouseSiteLocations(context, request, true);
    }

    @Transactional(readOnly = true)
    public List<WarehouseReferenceDTO> listByLocations(
            RequestContext context, WarehouseReferenceSearch request
    ) {
        return findWarehouseSiteLocations(context, request, false);
    }

    private List<WarehouseReferenceDTO> findWarehouseSiteLocations(
            RequestContext context, WarehouseReferenceSearch request, boolean requireSites
    ) {
        if (request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_reference_locations_required);
        }

        Set<Long> siteIds = requireSites ? CommonUtils.normalizePositiveIds(request.getSiteIds()) : Set.of();
        Set<Long> locationIds = CommonUtils.normalizePositiveIds(request.getLocationIds());
        Set<String> locationCodes = CommonUtils.normalizeReferenceCodes(request.getLocationCodes());

        if (siteIds.size() > 200 || locationIds.size() > 200 || locationCodes.size() > 200) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_reference_limit_exceeded);
        }
        if (requireSites && siteIds.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_reference_sites_required);
        }
        if (locationIds.isEmpty() && locationCodes.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_reference_locations_required);
        }

        Set<Long> querySiteIds = siteIds.isEmpty() ? Set.of(-1L) : siteIds;
        Set<Long> queryLocationIds = locationIds.isEmpty() ? Set.of(-1L) : locationIds;
        Set<String> queryLocationCodes = locationCodes.isEmpty() ? Set.of("#") : locationCodes;
        PageRequest limit = PageRequest.of(0, 401);

        List<WarehouseReferenceDTO> results = new ArrayList<>(repo.findWarehouseSiteLocations(
                context.getCompanyId(), context.getRequester(),
                querySiteIds,
                queryLocationIds,
                queryLocationCodes,
                request.isPermission(), limit
        ));
        if (results.size() > 400) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_reference_limit_exceeded);
        }

        // The existing location reference also treats a warehouse as its own location.
        results.addAll(repo.findWarehouseReferences(
                context.getCompanyId(), context.getRequester(),
                querySiteIds,
                queryLocationIds,
                queryLocationCodes,
                request.isPermission(), limit
        ));
        if (results.size() > 400) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_reference_limit_exceeded);
        }
        return results.stream().distinct()
                .sorted(Comparator.comparing((WarehouseReferenceDTO row) ->
                                StringUtils.defaultString(row.siteCode()))
                        .thenComparing(row -> StringUtils.defaultString(row.warehouseCode()))
                        .thenComparing(row -> StringUtils.defaultString(row.locationCode())))
                .toList();
    }

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, WarehouseDTO dto) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), dto.getCode()).ifPresent(warehouse -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_exists);
        });
    }

    private Site valid(RequestContext context, WarehouseDTO dto) {
        if (StringUtils.isEmpty(dto.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_code_required);
        }
        if (StringUtils.isEmpty(dto.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_name_required);
        }
        if (dto.getSiteId() == null && ObjectUtils.isEmpty(dto.getSiteCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_site_required);
        }

        // Validate dimensions if provided
        if (dto.getLength() != null || dto.getWidth() != null || dto.getHeight() != null) {
            if (dto.getDimensionUnit() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_dimension_unit_required);
            }
        }
        // Validate capacity if provided
        if (dto.getMaxWeight() != null && dto.getWeightUnit() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_weight_unit_required);
        }

        // Accept either reference; Warehouse persists siteId, so id wins when both are supplied.
        Site site = dto.getSiteId() != null
                ? siteService.findById(context, dto.getSiteId())
                : siteService.findByCode(context, dto.getSiteCode());
        dto.setSiteId(site.getId());
        dto.setSiteCode(site.getCode());
        validateConfigSite(dto, site);
        return site;
    }

    private void validateConfigSite(WarehouseDTO dto, Site site) {
        if (Boolean.FALSE.equals(site.getIsLocation())) {
            if (StringUtils.isNotEmpty(dto.getMaxLocationType())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse
                );
            }
            return;
        }

        if (StringUtils.isEmpty(dto.getMaxLocationType())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_type_required
            );
        }

        ApplicationConstants.WarehouseType maxType =
                ApplicationConstants.WarehouseType.fromValue(dto.getMaxLocationType());
        if (maxType == ApplicationConstants.WarehouseType.WAREHOUSE) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type
            );
        }
    }

    @Transactional
    public Warehouse create(RequestContext context, WarehouseDTO dto) {
        Site site = valid(context, dto);
        checkExists(context, dto);
        Warehouse warehouse = repo.save(Warehouse.of(context, dto, site.getId()));

        // Sync Cache
        WarehouseDTO warehouseDTO = MapperUtils.copy(warehouse, new WarehouseDTO());
        warehouseClient.putCache(context, List.of(warehouseDTO));

        // Send event notification
        sendWareHouseEvent(context, warehouse, ApplicationConstants.CMD_CREATE);

        return warehouse;
    }

    @Transactional
    public Warehouse update(RequestContext context, Long id, WarehouseDTO dto) {
        Warehouse warehouse = findById(context, id);
        Site site = valid(context, dto);
        warehouse.update(context, dto, site.getId());
        warehouse = repo.save(warehouse);

        // Sync Cache
        WarehouseDTO warehouseDTO = MapperUtils.copy(warehouse, new WarehouseDTO());
        warehouseClient.putCache(context, List.of(warehouseDTO));

        // Send event notification
        sendWareHouseEvent(context, warehouse, ApplicationConstants.CMD_UPDATE);
        return warehouse;
    }

    @Transactional
    public Warehouse disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public Warehouse changeStatus(RequestContext context, Long id, Integer status) {
        Warehouse warehouse = findById(context, id);
        warehouse.changeStatus(context, status);
        Warehouse warehouseUpdated = repo.save(warehouse);
        sendWareHouseEvent(context, warehouseUpdated, ApplicationConstants.CMD_CREATE);

        // Sync Cache
        WarehouseDTO warehouseDTO = MapperUtils.copy(warehouseUpdated, new WarehouseDTO());
        warehouseClient.putCache(context, List.of(warehouseDTO));

        return warehouse;
    }

    @Transactional
    public Warehouse enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public Warehouse findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Warehouse.class, id));
    }

    @Transactional(readOnly = true)
    public Stream<Warehouse> findByIds(RequestContext context, Set<Long> ids) {
        return repo.findByCompanyIdAndIdIn(context.getCompanyId(), ids);
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getListByIds(RequestContext context, Set<Long> ids) {
        List<WarehouseDTO> list = new ArrayList<>(getMapByIds(context, ids).values());
        fillSiteNames(context, list);
        return list;
    }

    public Map<Long, WarehouseDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        Map<Long, WarehouseDTO> results = new ConcurrentHashMap<>();
        if (ObjectUtils.isEmpty(ids)) {
            return results;
        }
        Set<Long> finds = new HashSet<>(ids);
        Map<Long, WarehouseDTO> cached = warehouseClient.getCacheByIds(context, finds);

        if (ObjectUtils.isNotEmpty(cached)) {
            results.putAll(cached);
            finds.removeAll(cached.keySet());
        }

        if (ObjectUtils.isEmpty(finds)) {
            return results;
        }

        Map<Long, WarehouseDTO> missDTOs = repo.getByIds(context.getCompanyId(), new HashSet<>(finds))
                .collect(Collectors.toMap(WarehouseDTO::getId, dto -> dto));

        if (ObjectUtils.isNotEmpty(missDTOs)) {
            warehouseClient.putCache(context, missDTOs.values().stream().toList());
        }

        results.putAll(missDTOs);
        return results;
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getByCodes(RequestContext context, Set<String> codes) {
        List<WarehouseDTO> results = new ArrayList<>(getMapByCodes(context, codes).values());
        fillSiteNames(context, results);
        return results;
    }

    @Transactional(readOnly = true)
    public Map<String, WarehouseDTO> getMapByCodes(RequestContext context, Set<String> codes) {
        Map<String, WarehouseDTO> results = new ConcurrentHashMap<>();
        if (ObjectUtils.isEmpty(codes)) {
            return results;
        }

        Set<String> finds = new HashSet<>(codes);
        Map<String, WarehouseDTO> cached = warehouseClient.getMapByCodes(context, finds);

        if (ObjectUtils.isNotEmpty(cached)) {
            results.putAll(cached);
            finds.removeAll(cached.keySet());
        }

        if (ObjectUtils.isEmpty(finds)) {
            return results;
        }

        List<WarehouseDTO> missDTOs;
        try (Stream<WarehouseDTO> stream = repo.getByCodes(context.getCompanyId(), new HashSet<>(finds))) {
            missDTOs = stream.toList();
        }
        if (ObjectUtils.isNotEmpty(missDTOs)) {
            warehouseClient.putCache(context, missDTOs);
            missDTOs.forEach(dto -> results.put(dto.getCode(), dto));
        }
        return results;
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> findByCodes(RequestContext context, Set<String> codes) {
        if (ObjectUtils.isEmpty(codes)) {
            return Collections.emptyList();
        }
        List<WarehouseDTO> list;
        try (Stream<WarehouseDTO> stream = repo.getByCodes(context.getCompanyId(), new HashSet<>(codes))) {
            list = stream.toList();
        }
        fillSiteNames(context, list);
        return list;
    }

    @Transactional(readOnly = true)
    public Map<String, WarehouseDTO> findMapByCodes(RequestContext context, Set<String> codes) {
        if (ObjectUtils.isEmpty(codes)) {
            return Collections.emptyMap();
        }
        List<WarehouseDTO> list;
        try (Stream<WarehouseDTO> stream = repo.getByCodes(context.getCompanyId(), new HashSet<>(codes))) {
            list = stream.toList();
        }
        fillSiteNames(context, list);
        return list.stream().collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity(), (existing, replacement) -> existing));
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> findDTOByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            return Collections.emptyList();
        }
        List<WarehouseDTO> list;
        try (Stream<WarehouseDTO> stream = repo.getByIds(context.getCompanyId(), new HashSet<>(ids))) {
            list = stream.toList();
        }
        fillSiteNames(context, list);
        return list;
    }

    @Transactional(readOnly = true)
    public Map<Long, WarehouseDTO> findMapByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            return Collections.emptyMap();
        }
        List<WarehouseDTO> list;
        try (Stream<WarehouseDTO> stream = repo.getByIds(context.getCompanyId(), new HashSet<>(ids))) {
            list = stream.toList();
        }
        fillSiteNames(context, list);
        return list.stream().collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (existing, replacement) -> existing));
    }

    @Transactional(readOnly = true)
    public Stream<Warehouse> findWarehouseByCodes(RequestContext context, Set<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Stream.empty();
        }
        return repo.findByCompanyIdAndCodeIn(context.getCompanyId(), codes);
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getBySiteIds(RequestContext context, Set<Long> siteIds) {
        try (Stream<WarehouseDTO> stream = repo.getBySiteIds(context.getCompanyId(), siteIds)) {
            List<WarehouseDTO> list = stream.toList();
            fillSiteNames(context, list);
            return list;
        }
    }

    @Transactional(readOnly = true)
    public List<Warehouse> findBySiteCode(RequestContext context, String siteCode, Integer status) {
        return repo.findByCompanyIdAndSiteCodeAndStatus(context.getCompanyId(), siteCode, status).toList();
    }

    @Transactional(readOnly = true)
    public Page<Warehouse> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    /**
     * Tìm kiếm warehouse phân trang theo mảng mã kho (keyWord/codes) hoặc mảng IDs.
     */
    @Transactional(readOnly = true)
    public Page<WarehouseDTO> searchByCodesOrIds(RequestContext context, BasicSearch request, Pageable pageable) {
        // Lọc các mã kho hợp lệ (loại bỏ null, rỗng và sentinel "#")
        Set<String> validCodes = Collections.emptySet();
        if (request != null && ObjectUtils.isNotEmpty(request.getKeyWord())) {
            validCodes = request.getKeyWord().stream()
                    .filter(c -> StringUtils.isNotBlank(c) && !"#".equals(c.trim()))
                    .map(String::trim)
                    .collect(Collectors.toSet());
        }
        if (validCodes.isEmpty() && request != null && ObjectUtils.isNotEmpty(request.getWarehouseCodes())) {
            validCodes = request.getWarehouseCodes().stream()
                    .filter(c -> StringUtils.isNotBlank(c) && !"#".equals(c.trim()))
                    .map(String::trim)
                    .collect(Collectors.toSet());
        }

        // Lọc các ID hợp lệ (loại bỏ null và sentinel <= 0 / -1L)
        Set<Long> validIds = Collections.emptySet();
        if (request != null && ObjectUtils.isNotEmpty(request.getIds())) {
            validIds = request.getIds().stream()
                    .filter(id -> id != null && id > 0)
                    .collect(Collectors.toSet());
        }

        // Gán sentinel values cho SQL query nếu tập hợp rỗng
        Set<String> codes = validCodes.isEmpty() ? Set.of("#") : validCodes;
        Set<Long> ids = validIds.isEmpty() ? Set.of(-1L) : validIds;

        Integer status = (request != null && request.getStatus() != null && request.getStatus() != -1) ? request.getStatus() : 1;

        Page<WarehouseDTO> page = repo.searchByCodesOrIds(context.getCompanyId(), codes, ids, status, pageable);
        if (page.hasContent()) {
            fillSiteNames(context, page.getContent());
        }
        return page;
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getAll(RequestContext context, WarehouseSearch search) {
        entityReferenceResolver.resolve(context, search);
        List<WarehouseDTO> list = repo.getAll(context.getCompanyId(), search.getTypes(), search.getStatus()).toList();
        fillSiteNames(context, list);
        return list;
    }

    @Transactional(readOnly = true)
    public Page<Warehouse> searchBySiteCode(RequestContext context, String siteCode, BasicSearch search, Pageable pageable) {
        return repo.searchBySiteCode(
                context.getCompanyId(),
                context.getRequester(),
                siteCode,
                search.getKeyword(),
                search.getStatus(),
                search.isPermission(),
                pageable
        );
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getListBy(RequestContext context, WarehouseSearch search) {
        entityReferenceResolver.resolve(context, search);
        List<WarehouseDTO> list = customRepo.getListBy(context, search);
        fillSiteNames(context, list);
        return list;
    }

    @Transactional(readOnly = true)
    public Map<Long, WarehouseDTO> getMapDTOByIds(RequestContext context, Set<Long> ids) {
        return repo.getByIds(context.getCompanyId(), ids)
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public List<WarehouseResponse> getAllWarehouse(RequestContext context) {
        try (Stream<WarehouseResponse> response = repo.getAllWarehouse(context.getCompanyId(), Set.of("#"))) {
            return response.toList();
        }
    }

    @Transactional
    public void syncFromMasterData(RequestContext context, WarehouseDTO dto) {
        Optional<Warehouse> existingWarehouse = Optional.empty();
        if (StringUtils.isNotBlank(dto.getCode())) {
            existingWarehouse = repo.findByCompanyIdAndCode(context.getCompanyId(), dto.getCode());
        }
        if (existingWarehouse.isEmpty() && dto.getId() != null) {
            existingWarehouse = repo.findByCompanyIdAndId(context.getCompanyId(), dto.getId());
        }

        Warehouse warehouse;
        if (existingWarehouse.isPresent()) {
            warehouse = existingWarehouse.get();
            Long siteId = warehouse.getSiteId();

            if (dto.getSiteId() != null || StringUtils.isNotBlank(dto.getSiteCode())) {
                Site site = StringUtils.isNotBlank(dto.getSiteCode())
                        ? siteService.findByCode(context, dto.getSiteCode())
                        : siteService.findById(context, dto.getSiteId());
                siteId = site.getId();
                dto.setSiteId(site.getId());
                dto.setSiteCode(site.getCode());

                if (dto.getMaxLocationType() == null) {
                    dto.setMaxLocationType(warehouse.getMaxLocationType());
                }
                validateConfigSite(dto, site);
            }

            if (!warehouse.updateSyncMD(context, dto, siteId)) {
                return;
            }
        } else {
            // Khong co entity cu de merge: khong cho tao kho moi tu payload partial.
            if (StringUtils.isNotBlank(dto.getSiteCode())) {
                Site site = siteService.findByCode(context, dto.getSiteCode());
                dto.setSiteId(site.getId());
            }
            Site site = valid(context, dto);
            warehouse = Warehouse.syncFromMD(context, dto, site.getId());
        }

        repo.save(warehouse);
        WarehouseDTO warehouseDTO = MapperUtils.copy(warehouse, new WarehouseDTO());
        warehouseClient.putCache(context, List.of(warehouseDTO));
    }

    private void sendWareHouseEvent(RequestContext context, Warehouse warehouse, String action) {
        EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
        Map<String, Object> payload = new HashMap<>();

        Map<String, Object> warehouseInfo = MapUtils.toMap(warehouse);
        payload.put("warehouse", warehouseInfo);
        payload.put("action", action);
        payload.put("entity", "warehouse");
        payload.put("uid", warehouse.getCreateBy() != null ? warehouse.getCreateBy() : "system");

        eventRequest.setPayload(payload);
        eventRequest.setCompanyId(context.getCompanyId());
        eventRequest.setEvent("sync-entity");

        afterCommit(() -> publishWarehouseEvent(context, warehouse.getId(), action, eventRequest));
    }

    private void publishWarehouseEvent(
            RequestContext context,
            Long warehouseId,
            String action,
            EventRequest<Map<String, Object>> eventRequest
    ) {
        try {
            StaticContextAccessor.getBean(EventPublish.class)
                    .publish("md-service", context.getCompanyId(), eventRequest);

            log.debug("Published warehouse event: {} for warehouse: {}", action, warehouseId);
        } catch (Exception e) {
            log.error("Failed to send warehouse event for warehouse: {}", warehouseId, e);
        }
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    @Transactional(readOnly = true)
    public Map<Long, WarehouseSiteResponse> getWareHouseActive(RequestContext context, Set<Long> ids) {
        return repo.getAllWarehouseByIds(context.getCompanyId(), ids, ApplicationConstants.ENTITY_ACTIVE).collect(Collectors.toMap(WarehouseSiteResponse::getId, item -> item));
    }

    @Transactional(readOnly = true)
    public List<Warehouse> findBySiteIdIn(RequestContext context, List<Long> siteId, Integer status) {
        return repo.findByCompanyIdAndSiteIdInAndStatus(context.getCompanyId(), siteId, status).toList();
    }

    @Transactional(readOnly = true)
    public List<WarehouseFlatNode> getWarehouseTree(RequestContext context, WarehouseSearch search) {
        Long companyId = context.getCompanyId();

        String keyword = StringUtils.trimToNull(search.getKeyword());
        boolean hasSearch = !keyword.contains("#");

        Set<String> searchSiteCodes = search.resolveSiteCodes();
        boolean hasSiteCodes = searchSiteCodes != null && !searchSiteCodes.isEmpty();

        List<Warehouse> warehouses;
        if (hasSiteCodes) {
            Set<Long> searchSiteIds = siteService.getByCodes(context, searchSiteCodes).stream()
                    .map(SiteDTO::getId).collect(Collectors.toSet());
            try (Stream<Warehouse> stream = repo.findByCompanyIdAndSiteIdInAndStatus(
                    companyId, new ArrayList<>(searchSiteIds), 1)) {
                warehouses = stream.toList();
            }
        } else {
            warehouses = repo.findByCompanyIdAndStatus(companyId, 1);
        }

        if (warehouses.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> siteIds = warehouses.stream()
                .map(Warehouse::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, SiteDTO> sitesMap = siteService.getMapByIds(context, siteIds);

        // Luôn loại bỏ warehouse thuộc site inactive
        warehouses = warehouses.stream()
                .filter(w -> {
                    SiteDTO site = sitesMap.get(w.getSiteId());
                    return site != null && Objects.equals(site.getStatus(), 1);
                })
                .toList();

        if (warehouses.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, Warehouse> warehouseMap = warehouses.stream()
                .collect(Collectors.toMap(Warehouse::getId, Function.identity(), (w1, w2) -> w1));

        Set<Long> warehouseIds = warehouseMap.keySet();

        Map<Long, WarehouseLocation> locationsMap;
        Set<Long> keptWarehouseIds = new HashSet<>();

        if (hasSearch) {
            String kw = keyword.toLowerCase();

            for (Warehouse w : warehouses) {
                String code = StringUtils.defaultString(w.getCode()).toLowerCase();
                String name = StringUtils.defaultString(w.getName()).toLowerCase();

                if (code.contains(kw) || name.contains(kw)) {
                    keptWarehouseIds.add(w.getId());
                }
            }

            locationsMap = loadMatchedLocationsWithParents(companyId, warehouseIds, keyword);

            for (WarehouseLocation wl : locationsMap.values()) {
                if (wl.getWarehouseId() != null && warehouseMap.containsKey(wl.getWarehouseId())) {
                    keptWarehouseIds.add(wl.getWarehouseId());
                }
            }
        } else {
            if (search.getLazy()) {
                // Lazy Loading mode: Do not load any locations initially, only return root warehouses
                locationsMap = new HashMap<>();
            } else {
                // Full Load mode: Load all active locations under these warehouses
                locationsMap = warehouseLocationRepo
                        .findByCompanyIdAndWarehouseIdIn(companyId, warehouseIds)
                        .stream()
                        .filter(loc -> Objects.equals(loc.getStatus(), 1))
                        .collect(Collectors.toMap(WarehouseLocation::getId, Function.identity()));
            }
        }

        List<WarehouseFlatNode> result = new ArrayList<>();

        for (Warehouse w : warehouses) {
            if (hasSearch && !keptWarehouseIds.contains(w.getId())) {
                continue;
            }

            SiteDTO site = sitesMap.get(w.getSiteId());

            result.add(WarehouseFlatNode.builder()
                    .id(w.getId())
                    .code(w.getCode())
                    .name(w.getName())
                    .type("warehouse")
                    .parentCode("#")
                    .siteCode(site != null ? site.getCode() : "")
                    .siteName(site != null ? site.getName() : "")
                    .maxLocationType(w.getMaxLocationType())
                    .status(w.getStatus())
                    .build());
        }

        for (WarehouseLocation wl : locationsMap.values()) {
            Warehouse wh = warehouseMap.get(wl.getWarehouseId());
            if (wh == null) {
                continue;
            }

            SiteDTO site = sitesMap.get(wh.getSiteId());

            WarehouseLocation parent = locationsMap.get(wl.getParentId());
            String parentCode = parent != null ? parent.getCode() : wh.getCode();

            result.add(WarehouseFlatNode.builder()
                    .id(wl.getId())
                    .code(wl.getCode())
                    .name(wl.getName())
                    .type(wl.getType())
                    .parentCode(parentCode)
                    .siteCode(site != null ? site.getCode() : "")
                    .siteName(site != null ? site.getName() : "")
                    .status(wl.getStatus())
                    .build());
        }

        return result;
    }

    private Map<Long, WarehouseLocation> loadMatchedLocationsWithParents(
            Long companyId,
            Set<Long> warehouseIds,
            String keyword
    ) {
        if (warehouseIds == null || warehouseIds.isEmpty()) {
            return new HashMap<>();
        }

        Map<Long, WarehouseLocation> result = new HashMap<>();

        List<WarehouseLocation> matchedLocations =
                warehouseLocationRepo.findMatchedLocations(companyId, warehouseIds, true, keyword);

        matchedLocations.stream()
                .filter(loc -> Objects.equals(loc.getStatus(), 1))
                .forEach(loc -> result.put(loc.getId(), loc));

        Set<Long> parentIds = matchedLocations.stream()
                .map(WarehouseLocation::getParentId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        int depth = 0;
        while (!parentIds.isEmpty() && depth++ < 20) {
            parentIds.removeAll(result.keySet());
            if (parentIds.isEmpty()) {
                break;
            }

            List<WarehouseLocation> parents =
                    warehouseLocationRepo.findAllByCompanyIdAndIdIn(companyId, parentIds);

            parents.stream()
                    .filter(loc -> Objects.equals(loc.getStatus(), 1))
                    .forEach(loc -> result.put(loc.getId(), loc));

            parentIds = parents.stream()
                    .map(WarehouseLocation::getParentId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
        }

        return result;
    }

    @Transactional(readOnly = true)
    public Page<WarehouseDTO> searchBySiteCodesWithRole(RequestContext context, WarehouseSearch search, Pageable pageable) {
        Set<String> siteCodes = search.resolveSiteCodes();
        Set<Long> siteIds = search.resolveSiteIds().stream()
                .filter(Objects::nonNull)
                .filter(id -> id != -1L)
                .collect(Collectors.toSet());
        if (siteIds.isEmpty()) siteIds = Set.of(-1L);
        if (siteCodes.isEmpty()) siteCodes = Set.of("#");

        return repo.searchBySiteReferencesWithRole(
                context.getCompanyId(),
                context.getRequester(),
                siteIds,
                siteCodes,
                search.getKeyword(),
                search.getStatus(),
                pageable
        );
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getWarehouseByUser(RequestContext context) {
        return repo.searchBySiteReferencesWithRole(
                context.getCompanyId(),
                context.getRequester(),
                Set.of(-1L),
                Set.of("#"),
                "#",
                -1,
                Pageable.unpaged()
        ).getContent();
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getWarehouseBySiteCodesWithRole(RequestContext context, WarehouseSearch search) {
        Set<String> siteCodes = search.resolveSiteCodes();
        Set<Long> siteIds = search.resolveSiteIds().stream()
                .filter(Objects::nonNull)
                .filter(id -> id != -1L)
                .collect(Collectors.toSet());
        if (siteIds.isEmpty() && siteCodes.isEmpty()) return Collections.emptyList();
        if (siteIds.isEmpty()) siteIds = Set.of(-1L);
        if (siteCodes.isEmpty()) siteCodes = Set.of("#");

        return repo.searchBySiteReferencesWithRole(
                context.getCompanyId(), context.getRequester(), siteIds, siteCodes,
                "#", -1, Pageable.unpaged()
        ).getContent();
    }

    public void fillSiteNames(RequestContext context, List<WarehouseDTO> dtos) {
        if (ObjectUtils.isEmpty(dtos)) {
            return;
        }
        Set<String> siteCodes = dtos.stream()
                .map(WarehouseDTO::getSiteCode)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());
        if (ObjectUtils.isEmpty(siteCodes)) {
            return;
        }
        Map<String, SiteDTO> siteMap = siteService.getByCodes(context, siteCodes).stream()
                .collect(Collectors.toMap(SiteDTO::getCode, Function.identity(), (a, b) -> a));
        dtos.forEach(dto -> {
            SiteDTO site = siteMap.get(dto.getSiteCode());
            if (site != null) {
                dto.setSiteName(site.getName());
            }
        });
    }
}
