package com.xdp.inv.wms.operation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Kế hoạch thực hiện một phần công việc, lưu tại {@code wms_task_line}.
 *
 * <p>Một {@link WmsTask} có nhiều dòng; một dòng có thể execute nhiều lần.
 * {@code quantity} là kế hoạch, {@code executedQuantity} là tổng đã thực hiện;
 * từng delta Picking/TRANSFER được lưu tại execution riêng để chống ghi lặp.</p>
 *
 * <p>refType quyết định refId: REQ-GI trỏ đến WmsRequestLine; GR/GI trỏ đến
 * InvTransaction; TRANSFER trỏ đến LotTransaction vế nguồn. Không dùng refLineId
 * thay refId: refLineId mang tham chiếu nghiệp vụ trước đó của dòng nguồn.</p>
 *
 * <p>Với Picking, service phải chốt lô, vị trí nguồn và stockSource khi lưu/gửi
 * duyệt/duyệt. inventoryStockId/inventoryLocationId là bucket tồn chính thức
 * đang giữ, fromLocationId/toLocationId là điểm lấy/staging vật lý. Hai nhóm
 * này có thể khác nhau sau Put-away; không gán thay cho nhau.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_task_line", indexes = {
        @Index(name = "idx_wms_tsk_line_task", columnList = "companyId, taskId"),
        @Index(name = "idx_wms_tsk_line_item", columnList = "companyId, itemId"),
        @Index(name = "idx_wms_tsk_line_site", columnList = "companyId, siteId"),
        @Index(name = "idx_wms_tsk_line_warehouse", columnList = "companyId, warehouseId"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskLine extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    /** ID WmsTask trong cùng companyId. */
    @Column(nullable = false)
    Long taskId;

    Long itemId;

    /** Chiều site/kho nguồn; với PUT_AWAY là site/kho của GR. */
    Long siteId;

    Long warehouseId;

    /** Site/kho đích của TRANSFER; Picking staging vẫn thuộc kho nguồn. */
    Long toSiteId;

    Long toWarehouseId;

    /** LotMaster của lô kế hoạch; Picking phải có lô dù item có quản lý lô hay không. */
    Long lotId;

    /**
     * ITEM_LOCATION là tồn vị trí, OFFICIAL_STOCK là tồn lô chính thức chưa cất.
     * Lưu String theo {@link PickingStockSource}; null legacy là ITEM_LOCATION.
     * Marker được sao chép sang execution, không suy đoán lại lúc dispatch/hoàn.
     */
    @Column(length = 30)
    String stockSource;

    /** Mã quét lô tại vị trí; không thay thế lotId của tồn chính thức. */
    @Column(length = 120)
    String locationLotCode;

    /** Lô đích của cặp TRANSFER, có thể khác lotId lô nguồn. */
    Long toLotId;

    /** Điểm lấy vật lý của Picking/TRANSFER; PUT_AWAY chỉ mang tham chiếu GR. */
    Long fromLocationId;

    /** Vị trí cất hàng/đích TRANSFER; Picking chỉ dùng khi MOVE_TO_STAGING. */
    Long toLocationId;

    /** Header REQ-GI nguồn; không phải ID GI sẽ được tạo sau Picking. */
    Long requestHeaderId;

    /** Allocation REQ-GI cha xác định phần tồn chính thức dòng này sử dụng. */
    Long requestAllocationId;

    /** ID ItemWarehouse của bucket được giữ và sẽ bị trừ khi GI ghi sổ. */
    Long inventoryStockId;

    /** Vị trí bucket chính thức, có thể khác fromLocationId vật lý sau Put-away. */
    Long inventoryLocationId;

    /** Lượng được lập kế hoạch trên dòng, không phải delta của lần execute. */
    @Column(nullable = false)
    BigDecimal quantity;

    /** Tổng đã execute; với Picking đây là lượng đã lấy, chưa chắc đã xuất GI. */
    @Column(nullable = false)
    @Builder.Default
    BigDecimal executedQuantity = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    String unit;

    /** Loại dòng nguồn, đi cùng refId và refHeaderCode. */
    @Column(length = 20)
    String refType;

    /** Mã đầu phiếu nguồn; task code có thể được sinh khác mã này. */
    @Column(name = "ref_header_code", length = 50)
    String refHeaderCode;

    /** Tham chiếu trước đó của dòng nguồn, được sao chép để truy vết. */
    Long refLineId;

    /** ID dòng nguồn thực sự, diễn giải theo refType, không phải ID execution. */
    Long refId;

    /** Tiến độ dòng theo WmsTaskState; không phải status workflow của đầu phiếu. */
    @Column(nullable = false, length = 20)
    String state;

    @Column(columnDefinition = "TEXT")
    String description;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

    public static WmsTaskLine of(RequestContext context, Long taskId, WmsTaskLineDTO dto, ItemDTO item, LotMaster lot, WarehouseLocation fromLoc, WarehouseLocation toLoc) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return WmsTaskLine.builder()
                .companyId(context.getCompanyId())
                .taskId(taskId)
                .siteId(dto.getSiteId())
                .warehouseId(dto.getWarehouseId())
                .itemId(item != null ? item.getId() : null)
                .lotId(lot != null ? lot.getId() : null)
                .stockSource(dto.getStockSource() != null
                        ? PickingStockSource.normalize(dto.getStockSource())
                        : null)
                .fromLocationId(fromLoc != null ? fromLoc.getId() : dto.getFromLocationId())
                .toLocationId(toLoc != null ? toLoc.getId() : dto.getToLocationId())
                .requestHeaderId(dto.getRequestHeaderId())
                .requestAllocationId(dto.getRequestAllocationId())
                .inventoryStockId(dto.getInventoryStockId())
                .inventoryLocationId(dto.getInventoryLocationId())
                .quantity(dto.getQuantity() != null ? dto.getQuantity() : BigDecimal.ZERO)
                .executedQuantity(BigDecimal.ZERO)
                .unit(dto.getUnit())
                .refType(dto.getRefType())
                .refHeaderCode(dto.getRefHeaderCode())
                .refLineId(dto.getRefLineId())
                .refId(dto.getRefId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .description(dto.getDescription())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                //.version(0L)
                .build();
    }

    /**
     * Chuẩn hóa tham chiếu PUT_AWAY về GR, không yêu cầu UI tự suy ra refType.
     */
    public void normalizeReferenceType(String taskType) {
        if (ApplicationConstants.WmsTaskType.PUT_AWAY.getCode()
                .equals(taskType)) {
            this.refType = ApplicationConstants.WmsRefType.GR.getCode();
        }
    }

    public static WmsTaskLine of(RequestContext context, Long taskId, InvTransactionDTO tx,
                                 ApplicationConstants.WmsRefType refType, String refHeaderCode) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        return WmsTaskLine.builder()
                .companyId(context.getCompanyId())
                .taskId(taskId)
                .siteId(tx.getSiteId())
                .warehouseId(tx.getWarehouseId())
                .itemId(tx.getItemId())
                .lotId(tx.getLotId())
                .fromLocationId(tx.getLocationId())
                .toLocationId(null)
                .quantity(tx.getQuantity() != null ? tx.getQuantity() : BigDecimal.ZERO)
                .executedQuantity(BigDecimal.ZERO)
                .unit(tx.getUnit())
                .refType(refType.getCode())
                .refHeaderCode(refHeaderCode)
                .refLineId(tx.getRefId())
                .refId(tx.getId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .description(tx.getDescription())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                //.version(0L)
                .build();
    }

    /**
     * Lập Picking từ GI theo vị trí thực tế. Một dòng GI có thể tách thành nhiều
     * task line nếu hàng nằm ở nhiều vị trí/lô; method chỉ tạo kế hoạch.
     */
    public static WmsTaskLine pickingPlan(
            RequestContext context,
            Long taskId,
            InvTransactionDTO tx,
            String refHeaderCode,
            Long lotId,
            Long sourceLocationId,
            BigDecimal quantity
    ) {
        WmsTaskLine line = of(
                context,
                taskId,
                tx,
                ApplicationConstants.WmsRefType.GI,
                refHeaderCode
        );
        line.setLotId(lotId);
        line.setFromLocationId(sourceLocationId);
        line.setQuantity(quantity);
        return line;
    }

    /**
     * Lập Picking từ REQ-GI trước GI: allocation giữ bucket chính thức,
     * physicalStock mô tả lô/vị trí lấy. Caller chốt stockSource từ nguồn đã chọn;
     * với OFFICIAL_STOCK, physicalStock chỉ là snapshot để lập kế hoạch, không
     * có nghĩa đã có row ItemLocation trong DB.
     */
    public static WmsTaskLine requestPickingPlan(
            RequestContext context,
            Long taskId,
            WmsRequestLine requestLine,
            ItemWarehouseAllocation allocation,
            ItemLocation physicalStock,
            BigDecimal quantity
    ) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        return WmsTaskLine.builder()
                .companyId(context.getCompanyId())
                .taskId(taskId)
                .requestHeaderId(requestLine.getHeaderId())
                .requestAllocationId(allocation.getId())
                .inventoryStockId(allocation.getItemWarehouseId())
                .inventoryLocationId(allocation.getLocationId())
                .siteId(requestLine.getSiteId())
                .warehouseId(requestLine.getWarehouseId())
                .toSiteId(requestLine.getToSiteId())
                .toWarehouseId(requestLine.getToWarehouseId())
                .itemId(requestLine.getItemId())
                .lotId(physicalStock.getLotId())
                .locationLotCode(physicalStock.getLocationLotCode())
                .fromLocationId(physicalStock.getLocationId())
                .toLocationId(requestLine.getToLocationId())
                .quantity(quantity)
                .executedQuantity(BigDecimal.ZERO)
                .unit(requestLine.getUnit())
                .refType(ApplicationConstants.WmsRefType.REQ_GI.getCode())
                .refHeaderCode(requestLine.getHeaderCode())
                .refLineId(requestLine.getRefId())
                .refId(requestLine.getId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .description(requestLine.getDescription())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                .build();
    }

    /** Lập TRANSFER từ đúng cặp LotTransaction nguồn/đích, refId trỏ về nguồn. */
    public static WmsTaskLine transferPlan(
            RequestContext context,
            Long taskId,
            String transferCode,
            LotTransaction source,
            LotTransaction target
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String creator = context.getRequester() != null
                ? context.getRequester()
                : "system";

        return WmsTaskLine.builder()
                .companyId(context.getCompanyId())
                .taskId(taskId)
                .siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId())
                .toSiteId(target.getSiteId())
                .toWarehouseId(target.getWarehouseId())
                .itemId(source.getItemId())
                .lotId(source.getLotId())
                .toLotId(target.getLotId())
                .fromLocationId(source.getLocationId())
                .toLocationId(target.getLocationId())
                .quantity(source.getQuantity())
                .executedQuantity(BigDecimal.ZERO)
                .unit(source.getUnit())
                .refType(ApplicationConstants.WmsRefType.TRANSFER.getCode())
                .refHeaderCode(transferCode)
                .refLineId(source.getRefId())
                .refId(source.getId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .description("Transfer pair " + source.getRefCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                .build();
    }

    /** Bản sao tạm mang executedQuantity là delta lần này, không lưu ghi đè tổng cũ. */
    public static WmsTaskLine executedDelta(WmsTaskLine source, BigDecimal executedDelta) {
        return WmsTaskLine.builder()
                .id(source.getId())
                .companyId(source.getCompanyId())
                .taskId(source.getTaskId())
                .itemId(source.getItemId())
                .siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId())
                .toSiteId(source.getToSiteId())
                .toWarehouseId(source.getToWarehouseId())
                .lotId(source.getLotId())
                .stockSource(source.getStockSource())
                .toLotId(source.getToLotId())
                .fromLocationId(source.getFromLocationId())
                .toLocationId(source.getToLocationId())
                .requestHeaderId(source.getRequestHeaderId())
                .requestAllocationId(source.getRequestAllocationId())
                .inventoryStockId(source.getInventoryStockId())
                .inventoryLocationId(source.getInventoryLocationId())
                .quantity(source.getQuantity())
                .executedQuantity(executedDelta)
                .unit(source.getUnit())
                .refType(source.getRefType())
                .refHeaderCode(source.getRefHeaderCode())
                .refLineId(source.getRefLineId())
                .refId(source.getRefId())
                .state(source.getState())
                .description(source.getDescription())
                .status(source.getStatus())
                .build();
    }

    /** Dòng tạm cho movement theo lô/vị trí thực lấy; không là kế hoạch mới. */
    public static WmsTaskLine pickingMovement(
            WmsTaskLine source,
            Long lotId,
            Long sourceLocationId,
            Long targetLocationId,
            BigDecimal quantity
    ) {
        return WmsTaskLine.builder()
                .id(source.getId())
                .companyId(source.getCompanyId())
                .taskId(source.getTaskId())
                .itemId(source.getItemId())
                .siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId())
                .lotId(lotId)
                .stockSource(source.getStockSource())
                .fromLocationId(sourceLocationId)
                .toLocationId(targetLocationId)
                .requestHeaderId(source.getRequestHeaderId())
                .requestAllocationId(source.getRequestAllocationId())
                .inventoryStockId(source.getInventoryStockId())
                .inventoryLocationId(source.getInventoryLocationId())
                .quantity(quantity)
                .executedQuantity(quantity)
                .unit(source.getUnit())
                .refType(source.getRefType())
                .refHeaderCode(source.getRefHeaderCode())
                .refLineId(source.getRefLineId())
                .refId(source.getRefId())
                .description(source.getDescription())
                .build();
    }

    /**
     * Cập nhật kế hoạch và tiến độ; caller phải kiểm tra không dưới lượng đã lấy.
     */
    public void adjustPlannedQuantity(
            RequestContext context,
            BigDecimal adjustedQuantity
    ) {
        this.quantity = adjustedQuantity;
        this.state = safe(executedQuantity).compareTo(adjustedQuantity) >= 0
                ? ApplicationConstants.WmsTaskState.COMPLETED.getCode()
                : ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode();
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(
                context.getRequestTime() != null
                        ? context.getRequestTime()
                        : Instant.now()
        );
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** Dùng snapshot execution để dispatch/hoàn hàng; không chọn lại lô hay nguồn. */
    public static WmsTaskLine pickingMovement(
            WmsPickingExecution execution,
            Long sourceLocationId,
            Long targetLocationId
    ) {
        return WmsTaskLine.builder()
                .id(execution.getTaskLineId())
                .companyId(execution.getCompanyId())
                .taskId(execution.getTaskId())
                .itemId(execution.getItemId())
                .siteId(execution.getSiteId())
                .warehouseId(execution.getWarehouseId())
                .lotId(execution.getLotId())
                .stockSource(execution.getStockSource())
                .fromLocationId(sourceLocationId)
                .toLocationId(targetLocationId)
                .requestHeaderId(execution.getRequestHeaderId())
                .requestAllocationId(execution.getRequestAllocationId())
                .inventoryStockId(execution.getInventoryStockId())
                .inventoryLocationId(execution.getInventoryLocationId())
                .quantity(execution.getQuantity())
                .executedQuantity(execution.getQuantity())
                .unit(execution.getUnit())
                .refType(ApplicationConstants.WmsRefType.GI.getCode())
                .refId(execution.getInvTransactionId())
                .build();
    }

    public void updateFromDTO(RequestContext context, WmsTaskLineDTO dto) {
        if (dto == null) return;
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        if (dto.getStockSource() != null) {
            this.stockSource = PickingStockSource.normalize(dto.getStockSource());
        }
        if (dto.getSiteId() != null) this.siteId = dto.getSiteId();
        if (dto.getWarehouseId() != null) this.warehouseId = dto.getWarehouseId();
        if (dto.getToSiteId() != null) this.toSiteId = dto.getToSiteId();
        if (dto.getToWarehouseId() != null) this.toWarehouseId = dto.getToWarehouseId();
        if (dto.getToLotId() != null) this.toLotId = dto.getToLotId();
        if (dto.getQuantity() != null) this.quantity = dto.getQuantity();
        if (dto.getExecutedQuantity() != null) this.executedQuantity = dto.getExecutedQuantity();
        if (dto.getUnit() != null) this.unit = dto.getUnit();
        if (dto.getRefType() != null) this.refType = dto.getRefType();
        if (dto.getRefHeaderCode() != null) this.refHeaderCode = dto.getRefHeaderCode();
        if (dto.getRefLineId() != null) this.refLineId = dto.getRefLineId();
        if (dto.getRefId() != null) this.refId = dto.getRefId();
        if (dto.getRequestHeaderId() != null) this.requestHeaderId = dto.getRequestHeaderId();
        if (dto.getRequestAllocationId() != null) this.requestAllocationId = dto.getRequestAllocationId();
        if (dto.getInventoryStockId() != null) this.inventoryStockId = dto.getInventoryStockId();
        if (dto.getInventoryLocationId() != null) this.inventoryLocationId = dto.getInventoryLocationId();
        if (dto.getFromLocationId() != null) this.fromLocationId = dto.getFromLocationId();
        if (dto.getToLocationId() != null) this.toLocationId = dto.getToLocationId();
        if (dto.getState() != null) this.state = dto.getState();
        if (dto.getDescription() != null) this.description = dto.getDescription();
        this.setUpdateBy(updater);
        this.setModifiedDate(now);
    }

    /**
     * Trả cặp ID/code từ master data đã nạp batch; entity không tự query danh mục.
     */
    public WmsTaskLineDTO toDTO(
            ItemDTO item,
            SiteDTO site,
            WarehouseDTO warehouse,
            LotMaster lot,
            WarehouseLocationDTO fromLocation,
            WarehouseLocationDTO toLocation,
            SiteDTO toSite,
            WarehouseDTO toWarehouse,
            LotMaster toLot
    ) {
        return WmsTaskLineDTO.builder()
                .id(this.getId())
                .siteId(this.getSiteId())
                .siteCode(site != null ? site.getCode() : null)
                .warehouseId(this.getWarehouseId())
                .warehouseCode(warehouse != null ? warehouse.getCode() : null)
                .toSiteId(this.getToSiteId())
                .toSiteCode(toSite != null ? toSite.getCode() : null)
                .toWarehouseId(this.getToWarehouseId())
                .toWarehouseCode(toWarehouse != null ? toWarehouse.getCode() : null)
                .taskId(this.getTaskId())
                .itemId(this.getItemId())
                .itemCode(item != null ? item.getCode() : null)
                .itemName(item != null ? item.getName() : null)
                .lotId(this.getLotId())
                .stockSource(this.getStockSource())
                .lotCode(lot != null ? lot.getCode() : null)
                .locationLotCode(this.getLocationLotCode())
                .toLotId(this.getToLotId())
                .toLotCode(toLot != null ? toLot.getCode() : null)
                .fromLocationId(this.getFromLocationId())
                .fromLocationCode(fromLocation != null ? fromLocation.getCode() : null)
                .fromLocationName(fromLocation != null ? fromLocation.getName() : null)
                .toLocationId(this.getToLocationId())
                .toLocationCode(toLocation != null ? toLocation.getCode() : null)
                .toLocationName(toLocation != null ? toLocation.getName() : null)
                .requestHeaderId(this.getRequestHeaderId())
                .requestAllocationId(this.getRequestAllocationId())
                .inventoryStockId(this.getInventoryStockId())
                .inventoryLocationId(this.getInventoryLocationId())
                .quantity(this.getQuantity())
                .executedQuantity(this.getExecutedQuantity())
                .unit(this.getUnit())
                .refType(this.getRefType())
                .refHeaderCode(this.getRefHeaderCode())
                .refLineId(this.getRefLineId())
                .refId(this.getRefId())
                .state(this.getState())
                .description(this.getDescription())
                .build();
    }

    /** Tương thích caller cũ không cần chiều đích site/kho/lô. */
    public WmsTaskLineDTO toDTO(
            ItemDTO item,
            SiteDTO site,
            WarehouseDTO warehouse,
            LotMaster lot,
            WarehouseLocationDTO fromLocation,
            WarehouseLocationDTO toLocation
    ) {
        return toDTO(
                item,
                site,
                warehouse,
                lot,
                fromLocation,
                toLocation,
                null,
                null,
                null
        );
    }
}
