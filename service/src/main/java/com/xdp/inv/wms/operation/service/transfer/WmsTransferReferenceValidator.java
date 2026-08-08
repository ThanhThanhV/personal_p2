package com.xdp.inv.wms.operation.service.transfer;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Kiểm tra tính nhất quán của cặp nguồn/đích khi lập Transfer task. */
@Component
@RequiredArgsConstructor
public class WmsTransferReferenceValidator {

    private final LotMasterRepo lotMasterRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;

    public void validate(
            RequestContext context,
            List<LotTransaction> sources,
            Map<String, LotTransaction> targetsByRefCode
    ) {
        List<LotTransaction> targets = sources.stream()
                .map(source -> targetsByRefCode.get(source.getRefCode()))
                .filter(Objects::nonNull)
                .toList();
        Set<Long> lotIds = Stream.concat(
                        sources.stream(),
                        targets.stream()
                )
                .map(LotTransaction::getLotId)
                .filter(Objects::nonNull)
                .filter(id -> id > 0)
                .collect(Collectors.toSet());
        Set<Long> locationIds = Stream.concat(
                        sources.stream(),
                        targets.stream()
                )
                .map(LotTransaction::getLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        lotIds
                )) {
            lots = stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity()
            ));
        }

        Map<Long, WarehouseLocation> locations;
        try (Stream<WarehouseLocation> stream = locationIds.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        locationIds
                )) {
            locations = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity()
            ));
        }

        boolean invalid = targets.size() != sources.size()
                || sources.stream().anyMatch(source -> {
            LotTransaction target = targetsByRefCode.get(source.getRefCode());
            LotMaster sourceLot = lots.get(source.getLotId());
            LotMaster targetLot = target != null
                    ? lots.get(target.getLotId())
                    : null;
            WarehouseLocation sourceLocation =
                    locations.get(source.getLocationId());
            WarehouseLocation targetLocation = target != null
                    ? locations.get(target.getLocationId())
                    : null;

            return target == null
                    || sourceLot == null
                    || targetLot == null
                    || sourceLocation == null
                    || targetLocation == null
                    || !Boolean.TRUE.equals(sourceLocation.getIsLeaf())
                    || !Boolean.TRUE.equals(targetLocation.getIsLeaf())
                    || !Objects.equals(
                    sourceLocation.getWarehouseId(),
                    source.getWarehouseId()
            )
                    || !Objects.equals(
                    targetLocation.getWarehouseId(),
                    target.getWarehouseId()
            )
                    || !matchesLotStorage(sourceLot, source)
                    || !matchesLotStorage(targetLot, target)
                    || !Objects.equals(source.getItemId(), target.getItemId());
        });

        if (invalid) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .lot_transaction_validate_invalid_transfer_pair
            );
        }
    }

    private boolean matchesLotStorage(
            LotMaster lot,
            LotTransaction transaction
    ) {
        return Objects.equals(lot.getItemId(), transaction.getItemId())
                && Objects.equals(lot.getSiteId(), transaction.getSiteId())
                && Objects.equals(
                lot.getWarehouseId(),
                transaction.getWarehouseId()
        )
                && Objects.equals(lot.getLocationId(), transaction.getLocationId());
    }

}

