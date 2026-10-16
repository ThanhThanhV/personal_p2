package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Abstract Base Class for WMS logistics task validation and execution strategy handlers.
 */
@Slf4j
public abstract class AbstractWmsTaskProcessSaveHandler implements WmsTaskProcessSaveHandler {

    @Autowired
    protected WarehouseLocationRepo warehouseLocationRepo;

    @Autowired
    protected WarehouseRepo warehouseRepo;

    @Autowired
    protected SiteRepo siteRepo;

    @Override
    public void validate(RequestContext context, WmsTask task, List<WmsTaskLine> details, List<WmsTaskExecutionDTO> executions) {
        if (task == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_blank_header);
        }
        if (ObjectUtils.isEmpty(executions)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_blank_executions);
        }
        Set<Long> executionLineIds = executions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (executionLineIds.size() != executions.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_duplicate_execution);
        }

        // Pass 1: Pre-index details by ID for O(1) lookups
        Map<Long, WmsTaskLine> detailMap = ObjectUtils.isEmpty(details) ? Map.of() :
                details.stream()
                        .filter(d -> d.getId() != null)
                        .collect(Collectors.toMap(WmsTaskLine::getId, f -> f, (a, b) -> a));

        // Pass 2: Collect Location Codes & Batch Load into Map via Stream
        Set<String> locCodes = executions.stream()
                .map(execution -> validationLocationCode(task, execution))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseLocation> locMap;
        if (locCodes.isEmpty()) {
            locMap = Map.of();
        } else {
            try (Stream<WarehouseLocation> stream = warehouseLocationRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), locCodes)) {
                locMap = stream.collect(Collectors.toMap(WarehouseLocation::getCode, f -> f, (a, b) -> a));
            }
        }

        Set<Long> warehouseIds = detailMap.values().stream()
                .map(WmsTaskLine::getWarehouseId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Warehouse> warehouseMap;
        try (Stream<Warehouse> stream = warehouseIds.isEmpty()
                ? Stream.empty()
                : warehouseRepo.streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(), warehouseIds)) {
            warehouseMap = stream.collect(Collectors.toMap(
                    Warehouse::getId,
                    warehouse -> warehouse
            ));
        }
        Set<Long> siteIds = detailMap.values().stream()
                .map(WmsTaskLine::getSiteId).filter(Objects::nonNull).collect(Collectors.toSet());
        warehouseMap.values().stream().map(Warehouse::getSiteId)
                .filter(Objects::nonNull).forEach(siteIds::add);
        Map<Long, Site> siteMap;
        try (Stream<Site> stream = siteIds.isEmpty()
                ? Stream.empty()
                : siteRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), siteIds)) {
            siteMap = stream.collect(Collectors.toMap(Site::getId, site -> site));
        }

        // Pass 3: Line by line validation with O(1) map lookups
        for (WmsTaskExecutionDTO exec : executions) {
            WmsTaskLine dtl = detailMap.get(exec.getTaskLineId());
            if (dtl == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_id,
                        exec.getTaskLineId());
            }

            Warehouse taskWarehouse = dtl.getWarehouseId() != null
                    ? warehouseMap.get(dtl.getWarehouseId()) : null;
            Long siteId = dtl.getSiteId() != null ? dtl.getSiteId()
                    : (taskWarehouse != null ? taskWarehouse.getSiteId() : null);
            Site taskSite = siteId != null
                    ? siteMap.get(siteId) : null;

            if (exec.getActualQuantity() == null || exec.getActualQuantity().signum() <= 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_executed_quantity,
                        dtl.getId());
            }
            BigDecimal planned = dtl.getQuantity() != null ? dtl.getQuantity() : BigDecimal.ZERO;
            BigDecimal executed = dtl.getExecutedQuantity() != null
                    ? dtl.getExecutedQuantity() : BigDecimal.ZERO;
            if (executed.add(exec.getActualQuantity()).compareTo(planned) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_remaining_quantity,
                        dtl.getId());
            }

            String validationLocationCode = validationLocationCode(task, exec);
            if (validationLocationCode != null) {
                // 1. Kiểm tra Nhà máy (Site) có bật cấu hình vị trí kho (isLocation = true) hay chưa
                if (taskSite != null && !Boolean.TRUE.equals(taskSite.getIsLocation())) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
                }

                WarehouseLocation loc = locMap.get(validationLocationCode);
                if (loc == null) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
                }

                // 2. Kiểm tra vị trí kho có thuộc đúng Kho quản lý của tác vụ không
                if (dtl.getWarehouseId() != null && loc.getWarehouseId() != null
                        && !Objects.equals(dtl.getWarehouseId(), loc.getWarehouseId())) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
                }

                // 3. Kiểm tra vị trí kho phải là nút lá (isLeaf = true)
                if (!Boolean.TRUE.equals(loc.getIsLeaf())) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
                }

                // 4. Kiểm tra loại vị trí không vượt quá cấp độ cấu hình tối đa của Kho (maxLocationType)
                if (taskWarehouse != null && ObjectUtils.isNotEmpty(taskWarehouse.getMaxLocationType()) && ObjectUtils.isNotEmpty(loc.getType())) {
                    try {
                        ApplicationConstants.WarehouseType maxTypeEnum = ApplicationConstants.WarehouseType.fromValue(taskWarehouse.getMaxLocationType());
                        ApplicationConstants.WarehouseType locTypeEnum = ApplicationConstants.WarehouseType.fromValue(loc.getType());
                        if (!maxTypeEnum.allowType(locTypeEnum)) {
                            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_exceeding_level);
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }

            // Custom line-by-line validation delegated to concrete subclasses
            validateLineCustom(context, task, dtl, exec, locMap);
        }
        validateBatchCustom(context, task, details, executions, detailMap);
    }

    private String validationLocationCode(WmsTask task, WmsTaskExecutionDTO execution) {
        if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())
                && execution.getActualLocationCode() != null
                && execution.getActualLocationCode().isBlank()) {
            // De handler Picking bao loi bat buoc nhap vi tri, khong lookup ma rong.
            return null;
        }
        if (ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType())
                && execution.getToLocationCode() != null) {
            return execution.getToLocationCode();
        }
        return execution.getActualLocationCode();
    }

    protected void validateLineCustom(RequestContext context, WmsTask task, WmsTaskLine detail,
                                      WmsTaskExecutionDTO execution, Map<String, WarehouseLocation> locMap) {
        // Overridable by subclasses
    }

    protected void validateBatchCustom(RequestContext context, WmsTask task, List<WmsTaskLine> lines,
                                       List<WmsTaskExecutionDTO> executions, Map<Long, WmsTaskLine> lineMap) {
        // Overridable by subclasses. All repository/API reads must be batch reads here.
    }

    @Override
    public void preProcess(RequestContext context, WmsTask task, List<WmsTaskLine> details, List<WmsTaskExecutionDTO> executions) {
        // Overridable by subclasses
    }
}
