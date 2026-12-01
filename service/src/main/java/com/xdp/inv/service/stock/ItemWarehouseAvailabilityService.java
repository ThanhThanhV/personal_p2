package com.xdp.inv.service.stock;

import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest.ModeSum;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilitySummary;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Điều phối tra cứu số tồn, giữ và khả dụng; không đọc chi tiết phiếu; danh mục lấy qua SDK MD theo lô.
 *
 * <p>Luồng xử lý: kiểm bộ lọc → chốt khoảng Instant → đọc snapshot DB một lần
 * → bổ sung metadata phân trang.</p>
 *
 * <p>Cùng một cấu trúc trả về số tồn, số giữ và khả dụng. Có ngày thì số tồn được
 * tính từ history; giữ vẫn là hiện tại. Khả dụng là số tồn đã chọn trừ phần giữ này,
 * không diễn giải thành lịch sử giữ ở cuối khoảng.</p>
 */
@Service
@RequiredArgsConstructor
@RegisterReflectionForBinding({
        ItemWarehouseAvailabilityRequest.class,
        ItemWarehouseAvailabilityResponse.class,
        ItemWarehouseAvailabilityRow.class,
        ItemWarehouseAvailabilityListRequest.class,
        ItemWarehouseAvailabilityListResponse.class,
        ItemWarehouseAvailabilitySummary.class
})
public class ItemWarehouseAvailabilityService {

    private final ItemWarehouseAvailabilityRepo repository;

    private final MdInventoryCatalog mdInventoryCatalog;

    /**
     * Đọc số dư và tổng giữ SO/DO/GI trong một snapshot DB.
     * Repository tự mở transaction chỉ đọc, không nạp phiếu hoặc HTTP enrich.
     */
    public ItemWarehouseAvailabilityResponse search(RequestContext context, ItemWarehouseAvailabilityRequest request) {
        validate(context, request);

        // Chỉ cần một đầu ngày là bật lịch sử. Thiếu cuối kỳ thì chốt ở thời điểm request.
        Instant toDate = ValidateUtils.availabilityToDate(request.getFromDate(), request.getToDate(),
                context.getRequestTime());
        boolean historical = toDate != null;

        ItemWarehouseAvailabilityResponse response = repository.search(
                context.getCompanyId(), request, toDate, historical);

        enrich(context, response.getContent());
        response.setPage(request.getPage());
        response.setSize(request.getSize());

        return response;
    }

    /**
     * Danh sách chỉ đọc tồn khi có cả nhà máy và hàng hóa. Ngày chỉ quyết định nguồn tồn;
     * giữ vẫn là hiện tại, cùng quy tắc với availability theo bucket.
     */
    public ItemWarehouseAvailabilityListResponse list(
            RequestContext context,
            ItemWarehouseAvailabilityListRequest request
    ) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0 || request == null
                || ValidateUtils.invalidIds(request.getSiteIds(), 500)
                || ValidateUtils.invalidIds(request.getItemIds(), 500)
                || ValidateUtils.invalidIds(request.getWarehouseIds(), 500)
                || ValidateUtils.invalidIds(request.getLocationIds(), 500)
                || ValidateUtils.invalidCodes(request.getSiteCodes(), 500)
                || ValidateUtils.invalidCodes(request.getItemCodes(), 500)
                || ValidateUtils.invalidCodes(request.getWarehouseCodes(), 500)
                || ValidateUtils.invalidCodes(request.getLocationCodes(), 500)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }

        Instant toDate = ValidateUtils.availabilityToDate(request.getFromDate(), request.getToDate(),
                context.getRequestTime());
        boolean historical = toDate != null;

        // Chặn bộ lọc thiếu ngay tại service, không biến tập rỗng thành truy vấn toàn bộ tồn.
        if ((ObjectUtils.isEmpty(request.getSiteCodes()) && ObjectUtils.isEmpty(request.getSiteIds()))
                || (ObjectUtils.isEmpty(request.getItemCodes()) && ObjectUtils.isEmpty(request.getItemIds()))) {
            ItemWarehouseAvailabilityListResponse response = new ItemWarehouseAvailabilityListResponse();
            response.setModeSum(request.getModeSum());
            return response;
        }

        // Resolve codes theo MD trước khi đọc số dư; không mutate payload của caller.
        ItemWarehouseAvailabilityListRequest resolved = new ItemWarehouseAvailabilityListRequest();
        BeanUtils.copyProperties(request, resolved);
        resolved.setItemIds(MapUtils.resolveIds(request.getItemIds(), request.getItemCodes(), () ->
                mdInventoryCatalog.itemsByCodes(context, request.getItemCodes()).values().stream()
                        .map(ItemDTO::getId).collect(Collectors.toSet())));
        resolved.setSiteIds(MapUtils.resolveIds(request.getSiteIds(), request.getSiteCodes(), () ->
                mdInventoryCatalog.sitesByCodes(context, request.getSiteCodes()).values().stream()
                        .map(SiteDTO::getId).collect(Collectors.toSet())));
        resolved.setWarehouseIds(MapUtils.resolveIds(request.getWarehouseIds(), request.getWarehouseCodes(), () ->
                mdInventoryCatalog.warehousesByCodes(context, request.getWarehouseCodes()).values().stream()
                        .map(WarehouseDTO::getId).collect(Collectors.toSet())));
        resolved.setLocationIds(MapUtils.resolveIds(request.getLocationIds(), request.getLocationCodes(), () ->
                mdInventoryCatalog.physicalLocationsByCodes(context, request.getLocationCodes()).values().stream()
                        .map(WarehouseLocationDTO::getId).collect(Collectors.toSet())));
        if (ValidateUtils.emptyResolved(request.getItemCodes(), resolved.getItemIds())
                || ValidateUtils.emptyResolved(request.getSiteCodes(), resolved.getSiteIds())
                || ValidateUtils.emptyResolved(request.getWarehouseCodes(), resolved.getWarehouseIds())
                || ValidateUtils.emptyResolved(request.getLocationCodes(), resolved.getLocationIds())) {
            ItemWarehouseAvailabilityListResponse response = new ItemWarehouseAvailabilityListResponse();
            response.setModeSum(request.getModeSum());
            return response;
        }
        ItemWarehouseAvailabilityListResponse response = repository.list(
                context.getCompanyId(), resolved, toDate, historical);
        enrich(context, response.getContent());
        response.setSummary(summarize(response.getContent(), request.getModeSum()));
        return response;
    }

    /** Kiểm ở service boundary để caller nội bộ cũng phải tuân thủ tenant và giới hạn đọc. */
    private void validate(RequestContext context, ItemWarehouseAvailabilityRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0 || request == null
                || request.getPage() < 0 || request.getSize() < 1 || request.getSize() > 200
                || ValidateUtils.invalidIds(request.getItemIds(), 500)
                || ValidateUtils.invalidIds(request.getWarehouseIds(), 500)
                || ValidateUtils.invalidIds(request.getSiteIds(), 500)
                || ValidateUtils.invalidIds(request.getLocationIds(), 500)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
    }

    /** Số dư/đơn vị lưu trong Kho được ưu tiên; đơn vị MD chỉ bù bucket allocation chưa có master/history. */
    private void enrich(RequestContext context, List<ItemWarehouseAvailabilityRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        Map<Long, ItemDTO> items = mdInventoryCatalog.itemsByIds(context,
                rows.stream().map(ItemWarehouseAvailabilityRow::getItemId)
                        .filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<Long, SiteDTO> sites = mdInventoryCatalog.sitesByIds(context,
                rows.stream().map(ItemWarehouseAvailabilityRow::getSiteId)
                        .filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<Long, WarehouseDTO> warehouses = mdInventoryCatalog.warehousesByIds(context,
                rows.stream().map(ItemWarehouseAvailabilityRow::getWarehouseId)
                        .filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<Long, WarehouseLocationDTO> locations = mdInventoryCatalog.locationsByIds(context,
                rows.stream().map(ItemWarehouseAvailabilityRow::getLocationId)
                        .filter(Objects::nonNull).collect(Collectors.toSet()));
        for (ItemWarehouseAvailabilityRow row : rows) {
            ItemDTO item = items.get(row.getItemId());
            SiteDTO site = sites.get(row.getSiteId());
            WarehouseDTO warehouse = warehouses.get(row.getWarehouseId());
            WarehouseLocationDTO location = row.getLocationId() == null ? null : locations.get(row.getLocationId());
            row.setItemCode(item == null ? null : item.getCode());
            row.setItemName(item == null ? null : item.getName());
            row.setSiteCode(site == null ? null : site.getCode());
            row.setSiteName(site == null ? null : site.getName());
            row.setWarehouseCode(warehouse == null ? null : warehouse.getCode());
            row.setWarehouseName(warehouse == null ? null : warehouse.getName());
            row.setLocationCode(location == null ? null : location.getCode());
            row.setLocationName(location == null ? null : location.getName());
            if (row.getUnit() == null && item != null) {
                row.setUnit(item.getUnit());
            }
        }
    }

    /** List không phân trang: cộng toàn bộ bucket sau khi bù đơn vị MD, không cộng trên riêng một trang. */
    private List<ItemWarehouseAvailabilitySummary> summarize(List<ItemWarehouseAvailabilityRow> rows,
            ModeSum mode) {
        if (mode == ModeSum.NONE) {
            return List.of();
        }
        Map<List<Object>, ItemWarehouseAvailabilitySummary> groups = new LinkedHashMap<>();
        for (ItemWarehouseAvailabilityRow row : rows) {
            ItemWarehouseAvailabilitySummary sample = new ItemWarehouseAvailabilitySummary();
            if (mode != ModeSum.ITEM) {
                sample.setSiteId(row.getSiteId());
                sample.setSiteCode(row.getSiteCode());
                sample.setSiteName(row.getSiteName());
            }
            if (mode == ModeSum.WAREHOUSE || mode == ModeSum.SITE_WAREHOUSE_ITEM) {
                sample.setWarehouseId(row.getWarehouseId());
                sample.setWarehouseCode(row.getWarehouseCode());
                sample.setWarehouseName(row.getWarehouseName());
            }
            if (mode == ModeSum.ITEM || mode == ModeSum.SITE_ITEM || mode == ModeSum.SITE_WAREHOUSE_ITEM) {
                sample.setItemId(row.getItemId());
                sample.setItemCode(row.getItemCode());
                sample.setItemName(row.getItemName());
            }
            sample.setUnit(row.getUnit());
            List<Object> key = new ArrayList<>();
            Collections.addAll(key, sample.getSiteId(), sample.getWarehouseId(), sample.getItemId(), sample.getUnit());
            ItemWarehouseAvailabilitySummary sum = groups.computeIfAbsent(key, ignored -> sample);
            sum.setOnHand(MapUtils.addNullable(sum.getOnHand(), row.getOnHand()));
            sum.setAllocated(MapUtils.addNullable(sum.getAllocated(), row.getAllocated()));
            sum.setAvailable(MapUtils.addNullable(sum.getAvailable(), row.getAvailable()));
        }
        Comparator<Long> ids = Comparator.nullsLast(Comparator.naturalOrder());
        return groups.values().stream().sorted(Comparator.comparing(ItemWarehouseAvailabilitySummary::getSiteId, ids)
                .thenComparing(ItemWarehouseAvailabilitySummary::getWarehouseId, ids)
                .thenComparing(ItemWarehouseAvailabilitySummary::getItemId, ids)
                .thenComparing(ItemWarehouseAvailabilitySummary::getUnit, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }
}
