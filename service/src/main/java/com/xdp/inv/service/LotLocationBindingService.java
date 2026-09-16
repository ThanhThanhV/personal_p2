package com.xdp.inv.service;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotBindingRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Ghi nhận dimension Location của lô MANUAL sau Put-away.
 *
 * <p>Không tạo LotMaster mới và không thay đổi tồn. Mỗi Location thực tế tạo một
 * binding con dưới binding Warehouse, phục vụ truy vết mã lô theo vị trí.</p>
 */
@Service
@RequiredArgsConstructor
public class LotLocationBindingService {

    private final LotMasterRepo lotMasterRepo;
    private final LotBindingRepo bindingRepo;
    private final WarehouseLocationRepo locationRepo;

    /** Tạo hoặc cập nhật lastUsedAt cho các binding Location của dòng Put-away hoàn tất. */
    @Transactional
    public void recordPutAwayBindings(RequestContext context, List<WmsTaskLine> completedLines) {
        if (completedLines == null || completedLines.isEmpty()) return;
        Set<Long> lotIds = completedLines.stream().map(WmsTaskLine::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream = lotIds.isEmpty() ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lots = stream.collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        }

        completedLines.stream()
                .filter(line -> line.getLotId() != null && line.getToLocationId() != null)
                .map(line -> new Target(lots.get(line.getLotId()), line.getToLocationId(), line.getRefId()))
                .filter(target -> target.lot() != null && target.lot().getLotBindingId() != null)
                .distinct()
                .forEach(target -> createOrTouchFromPutAway(context, target));
    }

    /** Ghi binding Location ngay khi GR nhận trực tiếp vào một vị trí cụ thể. */
    @Transactional
    public void recordReceiptBinding(RequestContext context, LotBinding warehouseBinding,
                                     Long locationId, Long sourceTransactionId) {
        if (warehouseBinding == null || locationId == null) return;
        createOrTouch(context, warehouseBinding, locationId, sourceTransactionId,
                ApplicationConstants.TransactionType.GR.name());
    }

    private void createOrTouchFromPutAway(RequestContext context, Target target) {
        LotMaster lot = target.lot();
        // Execute Put-away đã giữ Redis lock theo task/source/lot đến hết transaction.
        // Dùng cùng chiến lược lock của WMS, không bổ sung PESSIMISTIC_WRITE tại JPA.
        LotBinding parent = bindingRepo.findByCompanyIdAndId(context.getCompanyId(), lot.getLotBindingId())
                .filter(binding -> ApplicationConstants.LotBindingLevel.WAREHOUSE.name()
                        .equals(binding.getBindingLevel()))
                .filter(binding -> Objects.equals(binding.getItemId(), lot.getItemId()))
                .filter(binding -> Objects.equals(binding.getSiteId(), lot.getSiteId()))
                .filter(binding -> Objects.equals(binding.getWarehouseId(), lot.getWarehouseId()))
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible));
        createOrTouch(context, parent, target.locationId(), target.sourceTransactionId(),
                ApplicationConstants.WmsTaskType.PUT_AWAY.getCode());
    }

    private void createOrTouch(RequestContext context, LotBinding parent, Long locationId,
                               Long sourceTransactionId, String sourceType) {
        locationRepo.findByCompanyIdAndId(context.getCompanyId(), locationId)
                .filter(location -> Objects.equals(location.getStatus(), Constants.ENTITY_ACTIVE))
                .filter(location -> Objects.equals(location.getWarehouseId(), parent.getWarehouseId()))
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible));
        Instant now = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        LotBinding child = bindingRepo
                .findByCompanyIdAndParentBindingIdAndLocationIdAndBindingLevelAndStatus(
                        context.getCompanyId(), parent.getId(), locationId,
                        ApplicationConstants.LotBindingLevel.LOCATION.name(), Constants.ENTITY_ACTIVE)
                .orElseGet(() -> LotBinding.builder()
                        .id(SnowflakeId.getInstance().nextId())
                        .companyId(context.getCompanyId())
                        .lotCatalogId(parent.getLotCatalogId())
                        .itemId(parent.getItemId())
                        .siteId(parent.getSiteId())
                        .warehouseId(parent.getWarehouseId())
                        .bindingLevel(ApplicationConstants.LotBindingLevel.LOCATION.name())
                        .locationId(locationId)
                        .parentBindingId(parent.getId())
                        .firstSourceType(sourceType)
                        .firstTransactionId(sourceTransactionId)
                        .firstUsedAt(now)
                        .state(ApplicationConstants.LotCatalogState.ACTIVE.name())
                        .status(Constants.ENTITY_ACTIVE)
                        .createBy(context.getRequester())
                        .createDate(now)
                        .build());
        child.setLastUsedAt(now);
        child.setUpdateBy(context.getRequester());
        child.setModifiedDate(now);
        bindingRepo.save(child);
    }

    private record Target(LotMaster lot, Long locationId, Long sourceTransactionId) {
        @Override
        public boolean equals(Object value) {
            return value instanceof Target other
                    && Objects.equals(lot == null ? null : lot.getLotBindingId(),
                    other.lot == null ? null : other.lot.getLotBindingId())
                    && Objects.equals(locationId, other.locationId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(lot == null ? null : lot.getLotBindingId(), locationId);
        }
    }
}
