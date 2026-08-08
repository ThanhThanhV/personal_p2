package com.xdp.inv.wms.operation.service.inbound;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Chuẩn hóa lô GR và sinh mã lô vật lý theo vị trí cho Put-away. */
@Service
@RequiredArgsConstructor
public class WmsPutAwayTaskService {

    private final InvTransactionRepo transactionRepo;
    private final LotMasterRepo lotRepo;
    private final WarehouseLocationRepo locationRepo;
    private final WmsTaskLineRepo taskLineRepo;

    public void ensureFromSource(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> lines
    ) {
        if (task == null
                || !ApplicationConstants.WmsTaskType.PUT_AWAY.getCode()
                .equals(task.getTaskType())
                || CollectionUtils.isEmpty(lines)) {
            return;
        }

        Set<Long> sourceIds = lines.stream()
                .map(WmsTaskLine::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, InvTransaction> sourceById;
        try (Stream<InvTransaction> stream = sourceIds.isEmpty()
                ? Stream.empty()
                : transactionRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), sourceIds)) {
            sourceById = stream.collect(Collectors.toMap(
                    InvTransaction::getId, Function.identity()));
        }
        if (sourceById.size() != sourceIds.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source);
        }

        Set<Long> lotIds = sourceById.values().stream()
                .map(InvTransaction::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, LotMaster> lotById;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lotById = stream.collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        }

        Set<Long> locationIds = lines.stream()
                .map(WmsTaskLine::getToLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WarehouseLocation> locationById;
        try (Stream<WarehouseLocation> stream = locationIds.isEmpty()
                ? Stream.empty()
                : locationRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), locationIds)) {
            locationById = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId, Function.identity()));
        }

        List<WmsTaskLine> changed = new ArrayList<>();
        for (WmsTaskLine line : lines) {
            InvTransaction source = sourceById.get(line.getRefId());
            if (source == null || source.getLotId() == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                        line.getId());
            }
            if (line.getLotId() == null) {
                line.setLotId(source.getLotId());
                touch(context, line);
                changed.add(line);
            } else if (!Objects.equals(line.getLotId(), source.getLotId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                        line.getId());
            }

            if (line.getToLocationId() != null && line.getLocationLotCode() == null) {
                LotMaster lot = lotById.get(source.getLotId());
                WarehouseLocation location = locationById.get(line.getToLocationId());
                if (lot == null || location == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                            "PUT_AWAY_LOCATION_LOT_SOURCE_NOT_FOUND");
                }
                line.setLocationLotCode(buildLocationLotCode(lot, location));
                touch(context, line);
                if (!changed.contains(line)) {
                    changed.add(line);
                }
            }
        }
        if (!changed.isEmpty()) {
            taskLineRepo.saveAll(changed);
        }
    }

    private void touch(RequestContext context, WmsTaskLine line) {
        line.setUpdateBy(context.getRequester() != null
                ? context.getRequester() : "system");
        line.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime() : Instant.now());
    }

    private String buildLocationLotCode(LotMaster lot, WarehouseLocation location) {
        String lotPart = Optional.ofNullable(lot.getCode())
                .orElse(String.valueOf(lot.getId()));
        String locationPart = Optional.ofNullable(location.getCode())
                .orElse(String.valueOf(location.getId()));
        String code = ("PL-" + lotPart + "-" + locationPart)
                .replaceAll("[^A-Za-z0-9_-]", "_");
        return code.length() <= 120 ? code : code.substring(0, 120);
    }
}
