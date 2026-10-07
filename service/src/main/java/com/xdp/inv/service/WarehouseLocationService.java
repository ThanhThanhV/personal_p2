package com.xdp.inv.service;

import com.xdp.inv.dto.response.LocationResolved;
import com.xdp.inv.dto.response.PathResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.custom.WarehouseLocationCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.client.WarehouseLocationClient;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.WarehouseType;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseLocationService {

    final WarehouseLocationRepo repo;

    final WarehouseLocationCustomRepo customRepo;

    final WarehouseRepo warehouseRepo;

    final ItemWarehouseRepo itemWarehouseRepo;

    final WarehouseService warehouseService;

    final com.xdp.scm_inv.sdk.client.SiteClient siteClient;

    final WarehouseClient warehouseClient;

    final WarehouseLocationClient warehouseLocationClient;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, WarehouseLocationDTO dto) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), dto.getCode()).ifPresent(location -> {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_exists_code
            );
        });
    }

    private void validateMaxLocationType(Warehouse warehouse, WarehouseLocationDTO dto) {
        String maxLocType = warehouse.getMaxLocationType();
        if (StringUtils.isNotEmpty(maxLocType)) {
            WarehouseType maxTypeEnum = WarehouseType.fromValue(maxLocType);
            WarehouseType currentTypeEnum = WarehouseType.fromValue(dto.getType());
            if (!maxTypeEnum.allowType(currentTypeEnum)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_exceeding_level,
                        maxTypeEnum.getValue()
                );
            }
        }
    }

    private void validateParentLocationStock(RequestContext context, WarehouseLocationDTO dto) {
        if (dto.getParentId() != null) {
            WarehouseLocation parent = repo.findByCompanyIdAndId(context.getCompanyId(), dto.getParentId()).orElse(null);
            if (parent != null && Boolean.TRUE.equals(parent.getIsLeaf())) {
                boolean hasStock = itemWarehouseRepo.existsActiveInventoryByLocation(context.getCompanyId(), parent.getCode());
                if (hasStock) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_parent_has_stock
                    );
                }
            }
        }
    }

    private void valid(RequestContext context, WarehouseLocationDTO dto) {
        if (StringUtils.isBlank(dto.getCode())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required_code
            );
        }
        if (StringUtils.isBlank(dto.getName())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required_name
            );
        }
        if (dto.getWarehouseId() == null && ObjectUtils.isEmpty(dto.getWarehouseCode())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required_warehouse
            );
        }
        if (StringUtils.isBlank(dto.getType())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_required_type
            );
        }

        // WarehouseLocation persists warehouseId, so warehouseId is authoritative when both are supplied.
        Warehouse warehouse = dto.getWarehouseId() != null
                ? warehouseRepo.findByCompanyIdAndId(context.getCompanyId(), dto.getWarehouseId())
                        .orElseThrow(() -> new EntityNotFoundException(
                                Warehouse.class.getSimpleName(), dto.getWarehouseId()))
                : warehouseRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getWarehouseCode())
                        .orElseThrow(() -> new EntityNotFoundException(
                                Warehouse.class.getSimpleName(), dto.getWarehouseCode()));
        dto.setWarehouseCode(warehouse.getCode());
        dto.setWarehouseId(warehouse.getId());
        resolveParentReference(context, dto);

        // Chặn tạo vị trí chi tiết nếu nhà máy cấu hình dùng kho (isLocation = false)
        SiteDTO site = siteClient.getMapByIds(context, Set.of(warehouse.getSiteId())).get(warehouse.getSiteId());
        if (site != null && !Boolean.TRUE.equals(site.getIsLocation())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
        }

        validateMaxLocationType(warehouse, dto);
        validateParentLocationStock(context, dto);
    }

    private void resolveParentReference(RequestContext context, WarehouseLocationDTO dto) {
        WarehouseLocation parent = null;
        if (StringUtils.isNotEmpty(dto.getParentCode())) {
            parent = repo.findByCompanyIdAndCode(context.getCompanyId(), dto.getParentCode())
                    .orElseThrow(() -> new EntityNotFoundException(
                            WarehouseLocation.class.getSimpleName(),
                            dto.getParentCode()
                    ));
        } else if (dto.getParentId() != null) {
            parent = repo.findByCompanyIdAndId(context.getCompanyId(), dto.getParentId())
                    .orElseThrow(() -> new EntityNotFoundException(
                            WarehouseLocation.class,
                            dto.getParentId()
                    ));
        }

        if (parent == null) {
            dto.setParentId(null);
            return;
        }
        if (!Objects.equals(parent.getWarehouseId(), dto.getWarehouseId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_parent_warehouse
            );
        }
        dto.setParentId(parent.getId());
        dto.setParentCode(parent.getCode());
    }

    private void validateParentChild(WarehouseLocation parent, WarehouseLocationDTO child) {
        WarehouseType parentType = WarehouseType.fromValue(parent.getType());
        WarehouseType childType = WarehouseType.fromValue(child.getType());

        if (!parentType.canHaveChild()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_no_children,
                    parentType.getValue()
            );
        }

        if (!parentType.isValidChild(childType.getValue())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_child_type,
                    parentType.getValue(),
                    parentType.getChildValue()
            );
        }
    }

    private WarehouseLocation updateHierarchyFields(RequestContext context, WarehouseLocation location) {
        location.setIsLeaf(!repo.existsByCompanyIdAndParentId(context.getCompanyId(), location.getId()));
        if (location.getParentId() == null) {
            location.setLevel(1);
            return null;
        } else {
            WarehouseLocation parent = repo.findByCompanyIdAndId(context.getCompanyId(), location.getParentId())
                    .orElseThrow(() -> new EntityNotFoundException(WarehouseLocation.class, location.getParentId()));
            location.setLevel(parent.getLevel() + 1);
            parent.setIsLeaf(false);
            return repo.save(parent);
        }
    }

    private WarehouseLocation refreshLeaf(RequestContext context, Long locationId) {
        if (locationId == null) {
            return null;
        }
        WarehouseLocation location = repo.findByCompanyIdAndId(context.getCompanyId(), locationId)
                .orElse(null);
        if (location == null) {
            return null;
        }
        location.setIsLeaf(!repo.existsByCompanyIdAndParentId(context.getCompanyId(), locationId));
        return repo.save(location);
    }

    private void updateLocationCaches(RequestContext context, WarehouseLocation... locations) {
        List<WarehouseLocationDTO> locationDTOs = Arrays.stream(locations)
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(WarehouseLocation::getId, Function.identity(), (left, right) -> right))
                .values().stream()
                .map(location -> toDtoWithReferences(context, location))
                .toList();
        if (ObjectUtils.isNotEmpty(locationDTOs)) {
            warehouseLocationClient.putCache(context, locationDTOs);
        }
    }

    @Transactional
    public WarehouseLocation create(RequestContext context, WarehouseLocationDTO dto) {
        valid(context, dto);
        if (dto.getParentId() != null) {
            WarehouseLocation parent = repo.findByCompanyIdAndId(context.getCompanyId(), dto.getParentId())
                    .orElseThrow(() -> new EntityNotFoundException(WarehouseLocation.class, dto.getParentId()));
            validateParentChild(parent, dto);
        }
        checkExists(context, dto);
        processPath(context, dto);
        WarehouseLocation location = WarehouseLocation.of(context, dto);
        WarehouseLocation parent = updateHierarchyFields(context, location);
        WarehouseLocation saved = repo.save(location);
        updateLocationCaches(context, saved, parent);
        return saved;
    }

    @Transactional
    public WarehouseLocation update(RequestContext context, Long id, WarehouseLocationDTO dto) {
        WarehouseLocation location = findById(context, id);
        Long oldParentId = location.getParentId();
        String oldName = location.getName();
        String oldCode = location.getCode();
        valid(context, dto);
        if (dto.getParentId() != null) {
            WarehouseLocation parent = repo.findByCompanyIdAndId(context.getCompanyId(), dto.getParentId())
                    .orElseThrow(() -> new EntityNotFoundException(WarehouseLocation.class, dto.getParentId()));
            validateParentChild(parent, dto);
        }
        processPath(context, dto);
        location.update(context, dto);
        WarehouseLocation parent = updateHierarchyFields(context, location);
        WarehouseLocation updated = repo.save(location);
        WarehouseLocation oldParent = !Objects.equals(oldParentId, updated.getParentId())
                ? refreshLeaf(context, oldParentId)
                : null;
        if (!Objects.equals(oldParentId, dto.getParentId())
                || !Objects.equals(oldName, dto.getName())
                || !Objects.equals(oldCode, dto.getCode())) {
            updateDescendantsPaths(context, updated);
        }
        updateLocationCaches(context, updated, parent, oldParent);
        return updated;
    }

    @Transactional
    protected void updateDescendantsPaths(RequestContext context, WarehouseLocation parent) {
        List<WarehouseLocation> children = repo.findByCompanyIdAndParentId(context.getCompanyId(), parent.getId());
        for (WarehouseLocation child : children) {
            WarehouseLocationDTO childDto = new WarehouseLocationDTO();
            childDto.setCode(child.getCode());
            childDto.setName(child.getName());
            childDto.setParentId(child.getParentId());
            processPath(context, childDto);
            child.setPathCode(childDto.getPathCode());
            child.setPathName(childDto.getPathName());
            repo.save(child);
            updateDescendantsPaths(context, child);
        }
    }

    @Transactional
    public WarehouseLocation disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public WarehouseLocation changeStatus(RequestContext context, Long id, Integer status) {
        WarehouseLocation location = findById(context, id);
        location.changeStatus(context, status);
        WarehouseLocation saved = repo.save(location);
        warehouseLocationClient.putCache(context, List.of(toDtoWithReferences(context, saved)));
        return saved;
    }

    private WarehouseLocationDTO toDtoWithReferences(RequestContext context, WarehouseLocation location) {
        WarehouseLocationDTO dto = MapperUtils.copy(location, new WarehouseLocationDTO());
        warehouseRepo.findByCompanyIdAndId(context.getCompanyId(), location.getWarehouseId())
                .ifPresent(warehouse -> dto.setWarehouseCode(warehouse.getCode()));
        if (location.getParentId() != null) {
            repo.findByCompanyIdAndId(context.getCompanyId(), location.getParentId())
                    .ifPresent(parent -> dto.setParentCode(parent.getCode()));
        }
        return dto;
    }

    @Transactional
    public WarehouseLocation enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public WarehouseLocation findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(WarehouseLocation.class, id));
    }


    @Transactional(readOnly = true)
    public List<WarehouseLocationDTO> getListBy(RequestContext context, String warehouseCode, BasicSearch search) {
        return customRepo.getListBy(context, warehouseCode, search);
    }

    @Transactional(readOnly = true)
    public Page<WarehouseLocation> getPageByWarehouse(RequestContext context, String warehouseCode, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndWarehouseId(context.getCompanyId(), warehouseCode, keyword, status, pageable);
    }

    private void processPath(RequestContext context, WarehouseLocationDTO dto) {
        Long parentId = dto.getParentId();
        if (parentId == null) {
            dto.setPathCode(dto.getCode());
            dto.setPathName(dto.getName());
            return;
        }

        WarehouseLocation parent = repo.findByCompanyIdAndId(context.getCompanyId(), parentId).orElse(null);
        if (parent == null) {
            dto.setPathCode(dto.getCode());
            dto.setPathName(dto.getName());
            return;
        }

        Map<Long, PathResponse> dataByMap = repo.findRecursiveByIds(context.getCompanyId(), Set.of(parent.getId()))
                .stream()
                .collect(Collectors.toMap(PathResponse::getId, Function.identity()));

        PathResponse data = dataByMap.get(parent.getId());
        if (ObjectUtils.isNotEmpty(data)) {
            dto.setPathCode(data.getPathCode() + "||" + dto.getCode());
            dto.setPathName(data.getPathName() + "||" + dto.getName());
        } else {
            dto.setPathCode(dto.getCode());
            dto.setPathName(dto.getName());
        }
    }

    @Transactional(readOnly = true)
    public Map<Long, WarehouseLocationDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            return Collections.emptyMap();
        }
        Map<Long, WarehouseLocationDTO> results = new HashMap<>();
        Set<Long> finds = new HashSet<>(ids);
        Map<Long, WarehouseLocationDTO> cached = warehouseLocationClient.getCacheByIds(context, finds);

        if (ObjectUtils.isNotEmpty(cached)) {
            cached.values().stream()
                    .filter(this::isWarehouseReference)
                    .forEach(location -> {
                        results.put(location.getId(), location);
                        finds.remove(location.getId());
                    });
        }

        if (ObjectUtils.isEmpty(finds)) {
            return results;
        }

        Map<Long, WarehouseLocationDTO> missDTOs = repo.getByIds(context.getCompanyId(), finds)
                .collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (a, b) -> a));

        if (ObjectUtils.isNotEmpty(missDTOs)) {
            warehouseLocationClient.putCache(context, missDTOs.values().stream().toList());
            results.putAll(missDTOs);
        }

        return results;
    }

    @Transactional(readOnly = true)
    public Map<Long, WarehouseLocationDTO> findMapByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            return Collections.emptyMap();
        }
        try (Stream<WarehouseLocationDTO> stream =
                     repo.getByIds(context.getCompanyId(), new HashSet<>(ids))) {
            return stream.collect(Collectors.toMap(
                    WarehouseLocationDTO::getId, Function.identity(), (a, b) -> a));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, WarehouseLocationDTO> getByCodes(RequestContext context, Set<String> codes) {
        if (ObjectUtils.isEmpty(codes)) {
            return Collections.emptyMap();
        }
        Map<String, WarehouseLocationDTO> results = new HashMap<>();
        Set<String> finds = new HashSet<>(codes);
        Map<String, WarehouseLocationDTO> cached = warehouseLocationClient.getMapByCodes(context, finds);

        if (ObjectUtils.isNotEmpty(cached)) {
            cached.values().stream()
                    .filter(this::isWarehouseReference)
                    .forEach(location -> {
                        results.put(location.getCode(), location);
                        finds.remove(location.getCode());
                    });
        }

        if (ObjectUtils.isEmpty(finds)) {
            return results;
        }

        try (Stream<WarehouseLocationDTO> stream = repo.getByCodes(context.getCompanyId(), finds)) {
            List<WarehouseLocationDTO> missDTOs = stream.toList();
            if (ObjectUtils.isNotEmpty(missDTOs)) {
                warehouseLocationClient.putCache(context, missDTOs);
                missDTOs.forEach(loc -> results.put(loc.getCode(), loc));
            }
        }

        Set<String> missingCodes = finds.stream()
                .filter(code -> !results.containsKey(code))
                .collect(Collectors.toSet());

        if (ObjectUtils.isNotEmpty(missingCodes)) {
            try (Stream<Warehouse> warehouseStream = warehouseService.findWarehouseByCodes(context, missingCodes)) {
                List<WarehouseLocationDTO> warehouseLocDTOs = new ArrayList<>();
                warehouseStream.forEach(wh -> {
                    WarehouseLocationDTO dto = WarehouseLocationDTO.builder()
                            .id(wh.getId())
                            .code(wh.getCode())
                            .name(wh.getName())
                            .type(wh.getType())
                            .siteId(wh.getSiteId())
                            .warehouseId(wh.getId())
                            .warehouseCode(wh.getCode())
                            .parentCode(null)
                            .pathCode(wh.getCode())
                            .pathName(wh.getName())
                            .level(0)
                            .description(wh.getDescription())
                            .companyId(wh.getCompanyId())
                            .createDate(wh.getCreateDate())
                            .createBy(wh.getCreateBy())
                            .modifiedDate(wh.getModifiedDate())
                            .updateBy(wh.getUpdateBy())
                            .version(wh.getVersion())
                            .status(wh.getStatus())
                            .build();
                    results.put(wh.getCode(), dto);
                    warehouseLocDTOs.add(dto);
                });
                if (!warehouseLocDTOs.isEmpty()) {
                    warehouseLocationClient.putCache(context, warehouseLocDTOs);
                }
            }
        }

        return results;
    }

    @Transactional(readOnly = true)
    public Map<String, WarehouseLocationDTO> findMapByCodes(
            RequestContext context, Set<String> codes
    ) {
        if (ObjectUtils.isEmpty(codes)) {
            return Collections.emptyMap();
        }

        Map<String, WarehouseLocationDTO> results;
        try (Stream<WarehouseLocationDTO> stream =
                     repo.getByCodes(context.getCompanyId(), new HashSet<>(codes))) {
            results = stream.collect(Collectors.toMap(
                    WarehouseLocationDTO::getCode, Function.identity(), (a, b) -> a));
        }

        Set<String> missingCodes = new HashSet<>(codes);
        missingCodes.removeAll(results.keySet());
        if (ObjectUtils.isNotEmpty(missingCodes)) {
            try (Stream<Warehouse> warehouseStream =
                         warehouseService.findWarehouseByCodes(context, missingCodes)) {
                warehouseStream.map(wh -> WarehouseLocationDTO.builder()
                                .id(wh.getId())
                                .code(wh.getCode())
                                .name(wh.getName())
                                .type(wh.getType())
                                .siteId(wh.getSiteId())
                                .warehouseId(wh.getId())
                                .warehouseCode(wh.getCode())
                                .parentCode(null)
                                .pathCode(wh.getCode())
                                .pathName(wh.getName())
                                .level(0)
                                .description(wh.getDescription())
                                .companyId(wh.getCompanyId())
                                .createDate(wh.getCreateDate())
                                .createBy(wh.getCreateBy())
                                .modifiedDate(wh.getModifiedDate())
                                .updateBy(wh.getUpdateBy())
                                .version(wh.getVersion())
                                .status(wh.getStatus())
                                .build())
                        .forEach(dto -> results.put(dto.getCode(), dto));
            }
        }
        return results;
    }

    private boolean isWarehouseReference(WarehouseLocationDTO location) {
        return location != null
                && Objects.equals(location.getId(), location.getWarehouseId())
                && Objects.equals(location.getCode(), location.getWarehouseCode())
                && (location.getLevel() == null || location.getLevel() <= 0);
    }

    /**
     * @deprecated Location mapping used only by legacy reports scheduled for removal.
     */
    @Deprecated(forRemoval = true)
    public Map<String, LocationResolved> buildLocationMap(Long companyId) {
        List<WarehouseLocation> all = repo.findByCompanyId(companyId);
        Map<Long, WarehouseLocation> locationMap = all.stream()
                .collect(Collectors.toMap(WarehouseLocation::getId, Function.identity()));

        Map<Long, String> warehouseNameMap = warehouseRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Warehouse::getId, Warehouse::getName, (a, b) -> a));

        Map<String, LocationResolved> result = new HashMap<>();
        for (WarehouseLocation wl : all) {
            LocationResolved resolved = new LocationResolved();
            resolved.setLocationCode(wl.getCode());
            resolved.setWarehouse(warehouseNameMap.get(wl.getWarehouseId()));

            WarehouseLocation current = wl;
            while (current != null) {
                if (current.getType() != null) {
                    switch (current.getType().toLowerCase()) {
                        case "zone":
                            resolved.setZone(current.getName());
                            break;
                        case "rack":
                            resolved.setRack(current.getName());
                            break;
                        case "cell":
                        case "bin":
                            resolved.setCell(current.getName());
                            break;
                    }
                }
                current = locationMap.get(current.getParentId());
            }
            result.put(wl.getCode(), resolved);
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Stream<WarehouseResponse> findWarehouseByIds(RequestContext context, Set<Long> findIds) {
        if (ObjectUtils.isEmpty(findIds)) {
            return Stream.empty();
        }
        return repo.findWarehouseByIds(context.getCompanyId(), findIds);
    }

    @Transactional(readOnly = true)
    public Stream<WarehouseResponse> findPathNameByIds(RequestContext context, Set<Long> findIds) {
        if (ObjectUtils.isEmpty(findIds)) {
            return Stream.empty();
        }
        try (Stream<WarehouseResponse> stream = repo.findPathNameByIds(context.getCompanyId(), findIds)) {
            return stream.toList().stream();
        } catch (Exception e) {
            log.error("---> Error findPathNameByIds, companyId={}, ids={}, error={}", context.getCompanyId(), findIds, e.getMessage());
            return Stream.empty();
        }
    }

    @Transactional(readOnly = true)
    public Stream<WarehouseResponse> findWarehouseByCodes(RequestContext context, Set<String> findCodes) {
        if (ObjectUtils.isEmpty(findCodes)) {
            return Stream.empty();
        }
        return repo.findWarehouseByCodes(context.getCompanyId(), findCodes);
    }

    @Transactional(readOnly = true)
    public List<WarehouseLocationDTO> getChildren(RequestContext context, String warehouseCode, String parentCode) {
        Long companyId = context.getCompanyId();
        List<WarehouseLocation> locations;

        if (StringUtils.isNotEmpty(parentCode)) {
            String requestedParentCode = parentCode;
            WarehouseLocation parent = repo.findByCompanyIdAndCode(companyId, requestedParentCode)
                    .orElseThrow(() -> new EntityNotFoundException(WarehouseLocation.class.getSimpleName(), requestedParentCode));
            locations = repo.findByCompanyIdAndParentIdAndStatusOrderByCodeAsc(companyId, parent.getId(), 1);
        } else if (warehouseCode != null) {
            locations = repo.findRootLocationsByWarehouse(companyId, warehouseCode, 1);
            parentCode = warehouseRepo.findByCompanyIdAndCode(companyId, warehouseCode).map(Warehouse::getCode).orElse(null);
        } else {
            return Collections.emptyList();
        }

        final String finalParentCode = parentCode;
        Map<Long, String> warehouseCodeMap = warehouseRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Warehouse::getId, Warehouse::getCode, (oldValue, newValue) -> oldValue));
        return locations.stream()
                .map(loc -> WarehouseLocationDTO.builder()
                        .id(loc.getId())
                        .code(loc.getCode())
                        .name(loc.getName())
                        .type(loc.getType())
                        .warehouseCode(warehouseCodeMap.get(loc.getWarehouseId()))
                        .warehouseId(loc.getWarehouseId())
                        .parentId(loc.getParentId())
                        .parentCode(finalParentCode)
                        .pathCode(loc.getPathCode())
                        .pathName(loc.getPathName())
                        .level(loc.getLevel())
                        .description(loc.getDescription())
                        .companyId(loc.getCompanyId())
                        .status(loc.getStatus())
                        .build())
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Map<String, WarehouseLocationDTO> resolveHierarchy(RequestContext context, Set<String> locationCodes) {
        if (ObjectUtils.isEmpty(locationCodes)) {
            return Collections.emptyMap();
        }

        Map<String, WarehouseLocationDTO> results = getByCodes(context, locationCodes);
        if (ObjectUtils.isEmpty(results)) {
            return Collections.emptyMap();
        }

        Set<String> warehouseCodes = results.values().stream()
                .map(WarehouseLocationDTO::getWarehouseCode)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());

        Map<String, WarehouseDTO> warehouseMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(warehouseCodes)) {
            warehouseService.getByCodes(context, warehouseCodes).forEach(wh -> warehouseMap.put(wh.getCode(), wh));
        }

        Set<String> siteCodes = warehouseMap.values().stream()
                .map(WarehouseDTO::getSiteCode)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());

        Map<String, SiteDTO> siteMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(siteCodes)) {
            siteMap.putAll(siteClient.getMapByCodes(context, siteCodes));
        }

        results.forEach((code, loc) -> {
            WarehouseDTO wh = warehouseMap.get(loc.getWarehouseCode());
            if (wh != null) {
                loc.setWarehouseName(wh.getName());
                loc.setSiteCode(wh.getSiteCode());
                SiteDTO site = siteMap.get(wh.getSiteCode());
                if (site != null) {
                    loc.setSiteName(site.getName());
                }
            }
        });

        return results;
    }

    @Transactional(readOnly = true)
    public List<WarehouseLocationDTO> searchTree(RequestContext context, BasicSearch search) {
        List<WarehouseLocationDTO> list = customRepo.searchTree(context, search);
        if (ObjectUtils.isEmpty(list)) {
            return Collections.emptyList();
        }

        Set<String> warehouseCodes = list.stream()
                .map(WarehouseLocationDTO::getWarehouseCode)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());

        Map<String, WarehouseDTO> warehouseMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(warehouseCodes)) {
            warehouseService.getByCodes(context, warehouseCodes).forEach(wh -> warehouseMap.put(wh.getCode(), wh));
        }

        Set<String> siteCodes = warehouseMap.values().stream()
                .map(WarehouseDTO::getSiteCode)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());

        Map<String, SiteDTO> siteMap = new HashMap<>();
        if (ObjectUtils.isNotEmpty(siteCodes)) {
            siteMap.putAll(siteClient.getMapByCodes(context, siteCodes));
        }

        list.forEach(loc -> {
            WarehouseDTO wh = warehouseMap.get(loc.getWarehouseCode());
            if (wh != null) {
                loc.setWarehouseName(wh.getName());
                loc.setSiteCode(wh.getSiteCode());
                SiteDTO site = siteMap.get(wh.getSiteCode());
                if (site != null) {
                    loc.setSiteName(site.getName());
                }
            }
        });

        return list;
    }
}
