package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskDetail;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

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
    public void validate(RequestContext context, WmsTask task, List<WmsTaskDetail> details, List<WmsTaskExecutionDTO> executions) {
        if (task == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }
        if (ObjectUtils.isEmpty(executions)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }

        Warehouse taskWarehouse = task.getWarehouseId() != null ?
                warehouseRepo.findByCompanyIdAndId(context.getCompanyId(), task.getWarehouseId()).orElse(null) : null;
        Long siteId = task.getSiteId() != null ? task.getSiteId() : (taskWarehouse != null ? taskWarehouse.getSiteId() : null);
        Site taskSite = siteId != null ? siteRepo.findByCompanyIdAndId(context.getCompanyId(), siteId).orElse(null) : null;

        // Pass 1: Pre-index details by ID for O(1) lookups
        Map<Long, WmsTaskDetail> detailMap = ObjectUtils.isEmpty(details) ? Map.of() :
                details.stream()
                        .filter(d -> d.getId() != null)
                        .collect(Collectors.toMap(WmsTaskDetail::getId, f -> f, (a, b) -> a));

        // Pass 2: Collect Location Codes & Batch Load into Map via Stream
        Set<String> locCodes = executions.stream()
                .map(WmsTaskExecutionDTO::getActualLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseLocation> locMap;
        if (locCodes.isEmpty()) {
            locMap = Map.of();
        } else {
            try (java.util.stream.Stream<WarehouseLocation> stream = warehouseLocationRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), locCodes)) {
                locMap = stream.collect(Collectors.toMap(WarehouseLocation::getCode, f -> f, (a, b) -> a));
            }
        }

        // Pass 3: Line by line validation with O(1) map lookups
        for (WmsTaskExecutionDTO exec : executions) {
            WmsTaskDetail dtl = detailMap.get(exec.getTaskDetailId());
            if (dtl == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
            }

            if (exec.getActualQuantity() == null || exec.getActualQuantity().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_check_value_lot_quantity_negative);
            }

            if (exec.getActualLocationCode() != null) {
                // 1. Kiểm tra Nhà máy (Site) có bật cấu hình vị trí kho (isLocation = true) hay chưa
                if (taskSite != null && !Boolean.TRUE.equals(taskSite.getIsLocation())) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
                }

                WarehouseLocation loc = locMap.get(exec.getActualLocationCode());
                if (loc == null) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
                }

                // 2. Kiểm tra vị trí kho có thuộc đúng Kho quản lý của tác vụ không
                if (task.getWarehouseId() != null && loc.getWarehouseId() != null
                        && !Objects.equals(task.getWarehouseId(), loc.getWarehouseId())) {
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
                    } catch (IllegalArgumentException ignored) {}
                }
            }

            // Custom line-by-line validation delegated to concrete subclasses
            validateLineCustom(context, task, dtl, exec, locMap);
        }
    }

    protected void validateLineCustom(RequestContext context, WmsTask task, WmsTaskDetail detail,
                                      WmsTaskExecutionDTO execution, Map<String, WarehouseLocation> locMap) {
        // Overridable by subclasses
    }

    @Override
    public void preProcess(RequestContext context, WmsTask task, List<WmsTaskDetail> details, List<WmsTaskExecutionDTO> executions) {
        // Overridable by subclasses
    }
}
