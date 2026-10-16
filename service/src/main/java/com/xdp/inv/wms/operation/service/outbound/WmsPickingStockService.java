package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.service.LotService;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Dung chung snapshot ton va quy tac chon lo cho tham chieu, lap ke hoach va thuc thi Picking.
 * Chi doc du lieu kho; viec phan bo trong snapshot khong ghi reservation hay thay doi so du DB.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WmsPickingStockService {

    private final ItemLocationRepo itemLocationRepo;
    private final LotMasterRepo lotMasterRepo;
    private final WarehouseLocationRepo locationRepo;
    private final ItemRepo itemRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final WmsPickingExecutionRepo executionRepo;

    /**
     * Gom ton vi tri va phan ton chinh thuc chua co item_location, sau do tru luong da duoc phan bo.
     * excludedPlanLineIds la cac dong dang thuc thi, can loai khoi ke hoach mo de tranh tru hai lan.
     */
    public Snapshot load(
            RequestContext context,
            Set<Long> sites,
            Set<Long> warehouses,
            Set<Long> items,
            Set<Long> excludedPlanLineIds
    ) {
        if (sites.isEmpty() || warehouses.isEmpty() || items.isEmpty()) {
            return new Snapshot(List.of(), Map.of());
        }

        // Nap du lieu theo batch truoc khi tinh toan, khong query theo tung dong yeu cau.
        List<ItemLocation> physical;
        try (Stream<ItemLocation> stream = itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                        context.getCompanyId(),
                        sites,
                        warehouses,
                        items
                )) {
            physical = stream.toList();
        }

        // Outbound luon can lo hop le, khong phu thuoc co lotManaged/useManualLot cua Item.
        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream = lotMasterRepo.streamPickingLots(
                context.getCompanyId(),
                sites,
                warehouses,
                items
        )) {
            Instant at = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
            lots = stream.filter(lot -> eligible(lot, at))
                    .collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        }

        Map<Long, Item> itemById;
        try (Stream<Item> stream = itemRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), items)) {
            itemById = stream.collect(Collectors.toMap(Item::getId, Function.identity()));
        }

        // Nap ca vi tri vat ly va vi tri cua bucket chinh thuc; hai vi tri co the khac nhau sau Put-away.
        Set<Long> locationIds = physical.stream()
                .map(ItemLocation::getLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        lots.values().stream()
                .map(LotMaster::getLocationId)
                .filter(Objects::nonNull)
                .forEach(locationIds::add);

        Map<Long, WarehouseLocation> locations;
        try (Stream<WarehouseLocation> stream = locationIds.isEmpty()
                ? Stream.empty()
                : locationRepo.findByCompanyIdAndIdIn(context.getCompanyId(), locationIds)) {
            locations = stream.collect(Collectors.toMap(WarehouseLocation::getId, Function.identity()));
        }

        // Gom cac row cung lo/vi tri thanh mot nguon, giu rieng luong da duoc dai dien o vi tri.
        Map<Key, Candidate> candidates = new LinkedHashMap<>();
        Map<Long, BigDecimal> represented = new HashMap<>();
        for (ItemLocation stock : physical) {
            LotMaster lot = lots.get(stock.getLotId());
            if (lot == null || !sameItemScope(lot, stock.getSiteId(), stock.getWarehouseId(), stock.getItemId())) {
                continue;
            }

            // Ton da nam o vi tri van duoc tinh la da dai dien, ke ca khi available bang 0.
            represented.merge(lot.getId(), safe(stock.getOnHand()), BigDecimal::add);

            WarehouseLocation location = locations.get(stock.getLocationId());
            if (!validLocation(location, stock.getWarehouseId()) || safe(stock.getAvailable()).signum() <= 0) {
                continue;
            }

            Key key = new Key(lot.getId(), stock.getLocationId(), PickingStockSource.ITEM_LOCATION);
            Candidate old = candidates.get(key);
            candidates.put(key, new Candidate(
                    key,
                    lot,
                    location,
                    stock.getLocationLotCode(),
                    safe(stock.getOnHand()).add(old == null ? BigDecimal.ZERO : old.onHand()),
                    safe(stock.getAvailable()).add(old == null ? BigDecimal.ZERO : old.available())
            ));
        }

        // Chi bo sung phan ton lo chua nam trong item_location, tranh dem trung ton chinh thuc va vat ly.
        // Picking luon can vi tri nguon. Ton cap kho chua co vi tri phai duoc Put-away truoc.
        for (LotMaster lot : lots.values()) {
            BigDecimal unlocated = safe(lot.getAvailable())
                    .subtract(represented.getOrDefault(lot.getId(), BigDecimal.ZERO));
            WarehouseLocation location = locations.get(lot.getLocationId());
            if (unlocated.signum() <= 0
                    || !validLocation(location, lot.getWarehouseId())) {
                continue;
            }

            Key key = new Key(lot.getId(), lot.getLocationId(), PickingStockSource.OFFICIAL_STOCK);
            candidates.put(key, new Candidate(key, lot, location, null, unlocated, unlocated));
        }

        // Mot lo co the co nhieu nguon, nhung tong luong lay van phai bi gioi han boi ton cua lo.
        Map<Long, BigDecimal> lotRemaining = lots.values().stream()
                .collect(Collectors.toMap(LotMaster::getId, lot -> safe(lot.getAvailable())));
        Snapshot snapshot = new Snapshot(new ArrayList<>(candidates.values()), lotRemaining);

        // Tru phan ke hoach chua thuc hien; loai chinh dong dang execute de khong tru nhu cau hai lan.
        try (Stream<WmsTaskLine> stream = taskLineRepo.streamActivePhysicalPlans(
                context.getCompanyId(),
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                Set.of(ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED),
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                sites,
                warehouses,
                items
        )) {
            stream.filter(line -> line.getId() == null || !excludedPlanLineIds.contains(line.getId()))
                    .forEach(line -> snapshot.subtract(
                            new Key(line.getLotId(), line.getFromLocationId(), source(line.getStockSource())),
                            safe(line.getQuantity())
                                    .subtract(safe(line.getExecutedQuantity()))
                                    .max(BigDecimal.ZERO)
                    ));
        }

        // Chi tru luong da lay nhung chua xuat. Hang da chuyen staging phai tru tai staging,
        // tranh hien thi lai hang nay nhu mot nguon co the lap Picking moi.
        try (Stream<WmsPickingExecution> stream = executionRepo.streamAllByCompanyIdAndItemIdInAndStateIn(
                context.getCompanyId(),
                items,
                Set.of(
                        ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                        ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
                )
        )) {
            stream.forEach(execution -> {
                boolean staged = ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                        .equals(execution.getLocationMode());
                snapshot.subtract(
                        new Key(
                                execution.getLotId(),
                                staged ? execution.getTargetLocationId() : execution.getSourceLocationId(),
                                staged ? PickingStockSource.ITEM_LOCATION : source(execution.getStockSource())
                        ),
                        safe(execution.getQuantity())
                                .subtract(safe(execution.getIssuedQuantity()))
                                .max(BigDecimal.ZERO)
                );
            });
        }

        // Chon lo theo phuong phap xuat cua Item; cung lo thi uu tien ITEM_LOCATION truoc OFFICIAL_STOCK.
        snapshot.candidates.sort((a, b) -> {
            Item item = itemById.get(a.lot().getItemId());
            int itemOrder = a.lot().getItemId().compareTo(b.lot().getItemId());
            if (itemOrder != 0) {
                return itemOrder;
            }

            int lotOrder = LotService.issueComparator(item == null ? null : item.getPricingMethod())
                    .compare(orderDTO(a.lot()), orderDTO(b.lot()));
            if (lotOrder != 0) {
                return lotOrder;
            }

            int sourceOrder = a.key().source().compareTo(b.key().source());
            return sourceOrder != 0
                    ? sourceOrder
                    : Comparator.nullsLast(Comparator.<Long>naturalOrder())
                            .compare(a.key().locationId(), b.key().locationId());
        });

        return snapshot;
    }

    /**
     * REQ-GI khong bat chi dinh lo, nhung phai du lo hop le trong dung bucket ton chinh thuc.
     * Buoc nay chi kiem tra, khong chot lo thuc lay hoac tao reservation.
     */
    public void validateRequestLots(RequestContext context, List<WmsRequestLine> lines) {
        if (!findRequestLotShortages(context, lines).isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
        }
    }

    /**
     * Kiem tra ton ngay khi luu/gui duyet/duyet, tru ke hoach khac va hang da lay chua xuat.
     * Loai cac dong cua chinh phieu khoi open plan, sau do cong don lai nhu cau con phai lay.
     */
    public void validatePlan(RequestContext context, List<WmsTaskLine> lines) {
        validatePlan(context, lines, false);
    }

    /**
     * Chi tu chon nguon cho dong REQ-GI moi chua luu va chua gui marker.
     * Dong cu, ke ca marker null, va nguon da chi dinh phai duoc giu nguyen.
     */
    public void resolveAndValidateNewPlanSources(RequestContext context, List<WmsTaskLine> lines) {
        validatePlan(context, lines, true);
    }

    private void validatePlan(RequestContext context, List<WmsTaskLine> lines, boolean resolveNewSources) {
        List<WmsTaskLine> remainingLines = lines.stream()
                .filter(line -> !ApplicationConstants.WmsTaskState.CANCELLED.getCode().equals(line.getState()))
                .filter(line -> safe(line.getQuantity()).subtract(safe(line.getExecutedQuantity()))
                        .compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
        if (remainingLines.isEmpty()) {
            return;
        }

        for (WmsTaskLine line : remainingLines) {
            if (line.getFromLocationId() == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id,
                        line.getId());
            }
        }

        Snapshot snapshot = load(
                context,
                remainingLines.stream().map(WmsTaskLine::getSiteId).collect(Collectors.toSet()),
                remainingLines.stream().map(WmsTaskLine::getWarehouseId).collect(Collectors.toSet()),
                remainingLines.stream().map(WmsTaskLine::getItemId).collect(Collectors.toSet()),
                lines.stream().map(WmsTaskLine::getId).filter(Objects::nonNull).collect(Collectors.toSet())
        );
        Map<Key, Candidate> candidates = snapshot.candidates().stream()
                .collect(Collectors.toMap(Candidate::key, Function.identity()));

        // Giu cho cac dong da chot nguon truoc, tranh dong AUTO chiem phan ton cua dong dich danh.
        List<WmsTaskLine> orderedLines = remainingLines.stream()
                .sorted(Comparator.comparing(line -> canResolveNewSource(line, resolveNewSources)))
                .toList();
        for (WmsTaskLine line : orderedLines) {
            BigDecimal quantity = safe(line.getQuantity()).subtract(safe(line.getExecutedQuantity()));
            if (canResolveNewSource(line, resolveNewSources)) {
                Candidate selected = selectNewPlanSource(line, quantity, snapshot, candidates);
                line.setStockSource(selected.key().source());
                line.setLocationLotCode(selected.locationLotCode());
            }
            String stockSource = source(line.getStockSource());
            Candidate candidate = candidates.get(new Key(line.getLotId(), line.getFromLocationId(), stockSource));
            // REQ-GI chi cho lay lo trong dung bucket da giu, ke ca khi vi tri vat ly khac bucket.
            boolean matches = candidate != null
                    && candidate.matches(line.getSiteId(), line.getWarehouseId(), line.getItemId(),
                            ApplicationConstants.WmsRefType.REQ_GI.getCode().equalsIgnoreCase(line.getRefType())
                                    ? line.getInventoryLocationId() : candidate.lot().getLocationId(),
                            line.getLotId());
            if (!matches || quantity.compareTo(snapshot.available(candidate)) > 0) {
                throw new BusinessException(PickingStockSource.isOfficial(stockSource)
                        ? ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                        : ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand);
            }
            snapshot.take(candidate, quantity);
        }
    }

    private boolean canResolveNewSource(WmsTaskLine line, boolean resolveNewSources) {
        return resolveNewSources
                && line.getId() == null
                && line.getStockSource() == null
                && ApplicationConstants.WmsRefType.REQ_GI.getCode().equalsIgnoreCase(line.getRefType());
    }

    /**
     * Uu tien ton vat ly, sau do moi dung phan ton chinh thuc chua duoc dai dien tai vi tri.
     * Khong doi lo/vi tri/bucket hoac tu tach dong; mot nguon phai du toan bo so luong dong.
     */
    private Candidate selectNewPlanSource(
            WmsTaskLine line,
            BigDecimal quantity,
            Snapshot snapshot,
            Map<Key, Candidate> candidates
    ) {
        for (String stockSource : List.of(PickingStockSource.ITEM_LOCATION, PickingStockSource.OFFICIAL_STOCK)) {
            Candidate candidate = candidates.get(new Key(line.getLotId(), line.getFromLocationId(), stockSource));
            if (candidate != null
                    && candidate.matches(line.getSiteId(), line.getWarehouseId(), line.getItemId(),
                            line.getInventoryLocationId(), line.getLotId())
                    && quantity.compareTo(snapshot.available(candidate)) <= 0) {
                return candidate;
            }
        }
        throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
    }

    /** Tra cac dong thieu lo sau khi cong don nhu cau, ke ca nhieu dong cung dung mot bucket. */
    public List<WmsRequestLine> findRequestLotShortages(
            RequestContext context,
            List<WmsRequestLine> lines
    ) {
        if (lines.isEmpty()) {
            return List.of();
        }

        Set<Long> sites = lines.stream()
                .map(WmsRequestLine::getSiteId)
                .collect(Collectors.toSet());
        Set<Long> warehouses = lines.stream()
                .map(WmsRequestLine::getWarehouseId)
                .collect(Collectors.toSet());
        Set<Long> items = lines.stream()
                .map(WmsRequestLine::getItemId)
                .collect(Collectors.toSet());

        List<LotMaster> lots;
        Instant at = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        try (Stream<LotMaster> stream = lotMasterRepo.streamPickingLots(
                context.getCompanyId(),
                sites,
                warehouses,
                items
        )) {
            lots = stream.filter(lot -> eligible(lot, at)).toList();
        }

        Map<Long, BigDecimal> remaining = lots.stream()
                .collect(Collectors.toMap(LotMaster::getId, lot -> safe(lot.getAvailable())));

        // Uu tien dong chi dinh lo, tranh dong AUTO dung het lo duy nhat cua dong dich danh.
        List<WmsRequestLine> ordered = lines.stream()
                .sorted(Comparator.comparing(line -> line.getLotId() == null))
                .toList();

        List<WmsRequestLine> shortages = new ArrayList<>();
        for (WmsRequestLine line : ordered) {
            BigDecimal needed = safe(line.getReqQuantity())
                    .subtract(safe(line.getExecutedQuantity()))
                    .subtract(safe(line.getCancelledQuantity()))
                    .max(BigDecimal.ZERO);

            // Chi dung lo cung item/site/kho va dung location chinh thuc; khong fallback cheo bucket.
            for (LotMaster lot : lots) {
                if (!sameItemScope(lot, line.getSiteId(), line.getWarehouseId(), line.getItemId())
                        || !Objects.equals(lot.getLocationId(), line.getLocationId())
                        || (line.getLotId() != null && !Objects.equals(lot.getId(), line.getLotId()))) {
                    continue;
                }

                BigDecimal used = needed.min(remaining.get(lot.getId()));
                remaining.put(lot.getId(), remaining.get(lot.getId()).subtract(used));
                needed = needed.subtract(used);
            }

            if (needed.compareTo(ApplicationConstants.EPSILON) > 0) {
                shortages.add(line);
            }
        }

        return shortages;
    }

    private static boolean eligible(LotMaster lot, Instant at) {
        return Objects.equals(lot.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                && lot.getCode() != null
                && !lot.getCode().isBlank()
                && safe(lot.getAvailable()).compareTo(ApplicationConstants.EPSILON) > 0
                && LotService.isNotExpired(lot.getExpiredDate(), at);
    }

    private static boolean validLocation(WarehouseLocation location, Long warehouse) {
        return location != null
                && Objects.equals(location.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                && location.getCode() != null
                && !location.getCode().isBlank()
                && Objects.equals(location.getWarehouseId(), warehouse)
                && Boolean.TRUE.equals(location.getIsLeaf());
    }

    private static boolean sameItemScope(LotMaster lot, Long site, Long warehouse, Long item) {
        return Objects.equals(lot.getSiteId(), site)
                && Objects.equals(lot.getWarehouseId(), warehouse)
                && Objects.equals(lot.getItemId(), item);
    }

    private static LotMasterDTO orderDTO(LotMaster lot) {
        return LotMasterDTO.builder()
                .id(lot.getId())
                .receiverDate(lot.getReceiverDate())
                .createDate(lot.getCreateDate())
                .expiredDate(lot.getExpiredDate())
                .build();
    }

    public static String source(String source) {
        return PickingStockSource.normalize(source);
    }

    private static BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** Phan biet hai nguon ton ngay ca khi chung lo va location. */
    public record Key(Long lotId, Long locationId, String source) {
    }

    /** Mot nguon co the lay; location vat ly co the khac location chinh thuc nam tren lot. */
    public record Candidate(
            Key key,
            LotMaster lot,
            WarehouseLocation location,
            String locationLotCode,
            BigDecimal onHand,
            BigDecimal available
    ) {

        public boolean matches(
                Long site,
                Long warehouse,
                Long item,
                Long inventoryLocation,
                Long lotId
        ) {
            return sameItemScope(lot, site, warehouse, item)
                    && Objects.equals(lot.getLocationId(), inventoryLocation)
                    && (lotId == null || Objects.equals(lotId, lot.getId()));
        }

        /** Adapter du lieu cho dong ke hoach, khong tao hoac luu row item_location vao DB. */
        public ItemLocation stock() {
            return ItemLocation.builder()
                    .itemId(lot.getItemId())
                    .siteId(lot.getSiteId())
                    .warehouseId(lot.getWarehouseId())
                    .lotId(lot.getId())
                    .locationId(key.locationId())
                    .locationLotCode(locationLotCode)
                    .onHand(onHand)
                    .available(available)
                    .build();
        }
    }

    /** So du tinh trong bo nho, tach gioi han tung nguon va gioi han tong cua moi lo. */
    public static final class Snapshot {

        private final List<Candidate> candidates;
        private final Map<Key, BigDecimal> remaining = new LinkedHashMap<>();
        private final Map<Long, BigDecimal> lotRemaining;

        private Snapshot(List<Candidate> candidates, Map<Long, BigDecimal> lotRemaining) {
            this.candidates = candidates;
            this.lotRemaining = new HashMap<>(lotRemaining);
            candidates.forEach(c -> remaining.put(c.key(), c.available()));
        }

        public List<Candidate> candidates() {
            return candidates;
        }

        /** Nguon con hang van khong duoc vuot tong lo con lai sau cac lan phan bo truoc. */
        public BigDecimal available(Candidate candidate) {
            return remaining.getOrDefault(candidate.key(), BigDecimal.ZERO)
                    .min(lotRemaining.getOrDefault(candidate.lot().getId(), BigDecimal.ZERO))
                    .max(BigDecimal.ZERO);
        }

        /** Tao ban sao de tinh goi y, khong lam giam available tren snapshot tra ve UI. */
        public Snapshot copy() {
            Snapshot copy = new Snapshot(candidates, lotRemaining);
            copy.remaining.clear();
            copy.remaining.putAll(remaining);
            return copy;
        }

        /** Phan bo tren snapshot sau khi kiem tra du luong, khong ghi bien dong kho. */
        public void take(Candidate candidate, BigDecimal quantity) {
            if (quantity.compareTo(available(candidate)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
            }

            subtract(candidate.key(), quantity);
        }

        // Luon tru ca nguon va tong lo, tranh phan bo trung qua nguon vat ly va chinh thuc.
        private void subtract(Key key, BigDecimal quantity) {
            remaining.computeIfPresent(key, (k, value) -> value.subtract(quantity).max(BigDecimal.ZERO));
            lotRemaining.computeIfPresent(key.lotId(), (k, value) -> value.subtract(quantity).max(BigDecimal.ZERO));
        }
    }
}
