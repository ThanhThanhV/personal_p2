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
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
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

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, WarehouseLocationDTO dto) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), dto.getCode()).ifPresent(location -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_exists);
        });
    }

    private void validateMaxLocationType(Warehouse warehouse, WarehouseLocationDTO dto) {
        String maxLocType = warehouse.getMaxLocationType();
        if (StringUtils.isNotEmpty(maxLocType)) {
            WarehouseType maxTypeEnum = WarehouseType.fromValue(maxLocType);
            WarehouseType currentTypeEnum = WarehouseType.fromValue(dto.getType());
            if (!maxTypeEnum.allowType(currentTypeEnum)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_exceeding_level
                );
            }
        }
    }

    private void validateParentLocationStock(RequestContext context, WarehouseLocationDTO dto) {
        String parentCode = dto.getParentCode();
        if (StringUtils.isNotEmpty(parentCode)) {
            WarehouseLocation parent = repo.findByCompanyIdAndCode(context.getCompanyId(), parentCode).orElse(null);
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
        if (StringUtils.isEmpty(dto.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_code_required);
        }
        if (StringUtils.isEmpty(dto.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_name_required);
        }
        if (ObjectUtils.isEmpty(dto.getWarehouseCode())) {
            throw new BusinessException("warehouseId is required");
        }
        if (StringUtils.isEmpty(dto.getType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_type_required);
        }

        Warehouse warehouse = warehouseRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getWarehouseCode())
                .orElseThrow(() -> new EntityNotFoundException(Warehouse.class.getSimpleName(), dto.getWarehouseCode()));
        dto.setWarehouseCode(warehouse.getCode());

        validateMaxLocationType(warehouse, dto);
        validateParentLocationStock(context, dto);
    }

    private void validateParentChild(WarehouseLocation parent, WarehouseLocationDTO child) {
        WarehouseType parentType = WarehouseType.fromValue(parent.getType());
        WarehouseType childType = WarehouseType.fromValue(child.getType());

        if (!parentType.canHaveChild()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_no_children,
                    parentType.getValue()
            );
        }

        if (!parentType.isValidChild(childType.getValue())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_invalid_child_type,
                    parentType.getValue(),
                    parentType.getChildValue()
            );
        }
    }

    @Transactional
    protected void updateHierarchyFields(RequestContext context, WarehouseLocation location) {
        if (StringUtils.isEmpty(location.getParentCode())) {
            location.setLevel(1);
            location.setIsLeaf(true);
        } else {
            WarehouseLocation parent = repo.findByCompanyIdAndCode(context.getCompanyId(), location.getParentCode())
                    .orElseThrow(() -> new EntityNotFoundException(WarehouseLocation.class.getSimpleName(), location.getParentCode()));
            location.setLevel(parent.getLevel() + 1);
            location.setIsLeaf(true);
            parent.setIsLeaf(false);
            repo.save(parent);
        }
    }

    @Transactional
    public WarehouseLocation create(RequestContext context, WarehouseLocationDTO dto) {
        valid(context, dto);
        if (StringUtils.isNotEmpty(dto.getParentCode())) {
            WarehouseLocation parent = repo.findByCompanyIdAndCode(context.getCompanyId(), dto.getParentCode())
                    .orElseThrow(() -> new EntityNotFoundException(WarehouseLocation.class.getSimpleName(), dto.getParentCode()));
            validateParentChild(parent, dto);
        }
        checkExists(context, dto);
        processPath(context, dto);
        WarehouseLocation location = repo.save(WarehouseLocation.of(context, dto));
        updateHierarchyFields(context, location);
        return repo.save(location);
    }

    @Transactional
    public WarehouseLocation update(RequestContext context, Long id, WarehouseLocationDTO dto) {
        WarehouseLocation location = findById(context, id);
        String oldParentCode = location.getParentCode();
        String oldName = location.getName();
        String oldCode = location.getCode();
        valid(context, dto);
        processPath(context, dto);
        location.update(context, dto);
        if (!Objects.equals(oldParentCode, location.getParentCode())) {
            updateHierarchyFields(context, location);
        }
        WarehouseLocation updated = repo.save(location);
        if (!Objects.equals(oldParentCode, dto.getParentCode())
                || !Objects.equals(oldName, dto.getName())
                || !Objects.equals(oldCode, dto.getCode())) {
            updateDescendantsPaths(context, updated);
        }
        return updated;
    }

    @Transactional
    protected void updateDescendantsPaths(RequestContext context, WarehouseLocation parent) {
        List<WarehouseLocation> children = repo.findByCompanyIdAndParentCode(context.getCompanyId(), parent.getCode());
        for (WarehouseLocation child : children) {
            WarehouseLocationDTO childDto = new WarehouseLocationDTO();
            childDto.setCode(child.getCode());
            childDto.setName(child.getName());
            childDto.setParentCode(child.getParentCode());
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
        return repo.save(location);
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
    public List<WarehouseLocationDTO> getListBy(RequestContext context, String warehouseCode, String keyword, Set<String> types, Integer status) {
        return customRepo.getListBy(context, warehouseCode, keyword, types, status);
    }

    @Transactional(readOnly = true)
    public Page<WarehouseLocation> getPageByWarehouse(RequestContext context, String warehouseCode, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndWarehouseId(context.getCompanyId(), warehouseCode, keyword, status, pageable);
    }

    private void processPath(RequestContext context, WarehouseLocationDTO dto) {
        String parentCode = dto.getParentCode();
        if (StringUtils.isEmpty(parentCode)) {
            dto.setPathCode(dto.getCode());
            dto.setPathName(dto.getName());
            return;
        }

        WarehouseLocation parent = repo.findByCompanyIdAndCode(context.getCompanyId(), parentCode).orElse(null);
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
        return repo.getByIds(context.getCompanyId(), ids)
                .collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public Map<String, WarehouseLocationDTO> getByCodes(RequestContext context, Set<String> codes) {
        if (ObjectUtils.isEmpty(codes)) {
            return Collections.emptyMap();
        }
        Map<String, WarehouseLocationDTO> results = new HashMap<>();
        try (Stream<WarehouseLocationDTO> stream = repo.getByCodes(context.getCompanyId(), codes)) {
            stream.forEach(loc -> results.put(loc.getCode(), loc));
        }

        Set<String> missingCodes = codes.stream()
                .filter(code -> !results.containsKey(code))
                .collect(Collectors.toSet());

        if (ObjectUtils.isNotEmpty(missingCodes)) {
            try (Stream<Warehouse> warehouseStream = warehouseService.findWarehouseByCodes(context, missingCodes)) {
                warehouseStream.forEach(wh -> {
                    WarehouseLocationDTO dto = WarehouseLocationDTO.builder()
                            .id(wh.getId())
                            .code(wh.getCode())
                            .name(wh.getName())
                            .type(wh.getType())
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
                });
            }
        }

        return results;
    }

    public Map<String, LocationResolved> buildLocationMap(Long companyId) {
        List<WarehouseLocation> all = repo.findByCompanyId(companyId);
        Map<String, WarehouseLocation> locationMap = all.stream()
                .collect(Collectors.toMap(WarehouseLocation::getCode, Function.identity()));

        Map<String, String> warehouseNameMap = warehouseRepo.findByCompanyId(companyId).stream()
                .collect(Collectors.toMap(Warehouse::getCode, Warehouse::getName, (a, b) -> a));

        Map<String, LocationResolved> result = new HashMap<>();
        for (WarehouseLocation wl : all) {
            LocationResolved resolved = new LocationResolved();
            resolved.setLocationCode(wl.getCode());
            resolved.setWarehouse(warehouseNameMap.get(wl.getWarehouseCode()));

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
                current = locationMap.get(current.getParentCode());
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
            locations = repo.findByCompanyIdAndParentCodeAndStatusOrderByCodeAsc(companyId, parentCode, 1);
        } else if (warehouseCode != null) {
            locations = repo.findRootLocationsByWarehouse(companyId, warehouseCode, 1);
            parentCode = warehouseRepo.findByCompanyIdAndCode(companyId, warehouseCode).map(Warehouse::getCode).orElse(null);
        } else {
            return Collections.emptyList();
        }

        final String finalParentCode = parentCode;
        return locations.stream()
                .map(loc -> WarehouseLocationDTO.builder()
                        .id(loc.getId())
                        .code(loc.getCode())
                        .name(loc.getName())
                        .type(loc.getType())
                        .warehouseCode(loc.getWarehouseCode())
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
}
