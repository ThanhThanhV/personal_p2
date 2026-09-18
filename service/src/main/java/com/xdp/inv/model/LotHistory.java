package com.xdp.inv.model;

// import com.fasterxml.jackson.annotation.JsonFormat;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.LotActionInfo;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import io.hypersistence.utils.hibernate.type.array.ListArrayType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Immutable
@Table(
        name = "lot_history",
        indexes = {
                @Index(
                        name = "lot_history_idx_main",
                        columnList = "companyId, transDate, siteId, warehouseId, itemId"
                ),
                @Index(
                        name = "lot_history_idx_lot_master",
                        columnList = "companyId, lotId, transDate"
                ),
                @Index(
                        name = "lot_history_idx_latest_lot",
                        columnList = "companyId, lotId, transDate, id"
                ),
                @Index(
                        name = "lot_history_idx_stock_key",
                        columnList = "companyId, itemId, siteId, warehouseId, locationId"
                ),
                @Index(
                        name = "lot_history_idx_item",
                        columnList = "companyId, itemId, transDate"
                ),
                @Index(
                        name = "lot_history_idx_warehouse",
                        columnList = "companyId, warehouseId, transDate"
                ),
                @Index(
                        name = "lot_history_idx_location",
                        columnList = "companyId, warehouseId, locationId, transDate"
                ),
                @Index(
                        name = "lot_history_idx_header",
                        columnList = "companyId, invHeaderId"
                ),
                @Index(
                        name = "lot_history_idx_transaction",
                        columnList = "companyId, invTransactionId"
                ),
                @Index(
                        name = "lot_history_idx_action_command",
                        columnList = "companyId, action, command, transDate"
                ),
                @Index(
                        name = "lot_history_idx_type",
                        columnList = "companyId, type, transDate"
                ),
                @Index(
                        name = "lot_history_idx_status",
                        columnList = "companyId, status"
                )
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "LotHistory", description = "Lịch sử biến động số lượng và giá trị của lô")
public class LotHistory extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    @Schema(description = "Định danh lịch sử lô", example = "1000000000001", accessMode = Schema.AccessMode.READ_ONLY)
    Long id;

    @Schema(description = "Định danh chứng từ kho", example = "1000000000101")
    Long invHeaderId;

    @Schema(description = "Định danh dòng giao dịch kho", example = "1000000000201")
    Long invTransactionId;

    @Schema(description = "Định danh lô", example = "1000000000301")
    Long lotId;

    @Column(nullable = false)
    @Schema(description = "Định danh hàng hóa", example = "1000000000401", requiredMode = Schema.RequiredMode.REQUIRED)
    Long itemId;

    @Column(nullable = false)
    @Schema(description = "Định danh nhà máy", example = "1000000000501", requiredMode = Schema.RequiredMode.REQUIRED)
    Long siteId;

    @Column(nullable = false)
    @Schema(description = "Định danh kho", example = "1000000000601", requiredMode = Schema.RequiredMode.REQUIRED)
    Long warehouseId;

    @Schema(description = "Định danh vị trí kho", example = "1000000000701", nullable = true)
    Long locationId;

    @Schema(description = "Loại vị trí kho", example = "STORAGE", nullable = true)
    String locationType;

    // Ngày giao dịch
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    @Schema(description = "Thời điểm giao dịch", example = "2026-09-18T08:30:00Z")
    Instant transDate;

    @Schema(description = "Mã chứng từ", example = "GR-20260918-001")
    String transCode;

    @Schema(description = "Loại giao dịch", example = "GR")
    String transType;

    @Schema(description = "Hành động trên lô", example = "CREATE")
    String action;

    @Schema(description = "Chiều biến động", example = "INCREASE")
    String command;

    @Schema(description = "Loại lịch sử", example = "TRANSACTION")
    String type;

    @Column(columnDefinition = "text")
    @Schema(description = "Mô tả biến động", example = "Nhập kho tạo lô")
    String description;

    // So luong
    @Column(precision = 38, scale = 6)
    @Schema(description = "Số lượng biến động", example = "10.000000")
    BigDecimal quantity;

    // Kha dung
    @Column(precision = 38, scale = 6)
    @Schema(description = "Số lượng khả dụng sau biến động", example = "90.000000")
    BigDecimal available;

    @Schema(description = "Tham chiếu giao dịch", example = "PO-20260918-001", nullable = true)
    String transactionRef;

    // Đơn vị tính
    @Schema(description = "Đơn vị tính", example = "CAI")
    String unit;

    // Giá
    @Column(precision = 38, scale = 6)
    @Schema(description = "Đơn giá tại thời điểm biến động", example = "125000.000000")
    BigDecimal unitCost;

    // Total amount = unitCost * quantity
    @Column(precision = 38, scale = 6)
    @Schema(description = "Tổng giá trị biến động", example = "1250000.000000")
    BigDecimal totalAmount;

    // Quản lý lô gốc
    @Schema(description = "Loại đối tượng cha", example = "LotMaster", nullable = true)
    String parentType;

    @Schema(description = "Định danh đối tượng cha", example = "1000000000301", nullable = true)
    Long parentId;

    @Schema(description = "Tuần kế toán", example = "2026-W38", nullable = true)
    String week;

    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    @Schema(description = "Dữ liệu lô trước khi thay đổi", accessMode = Schema.AccessMode.READ_ONLY, nullable = true)
    Map<String, Object> oldData;

    @Type(ListArrayType.class)
    @Convert(disableConversion = true)
    @Column(name = "source_his_ids", columnDefinition = "bigint[]")
    @Schema(description = "Danh sách lịch sử nguồn liên quan", accessMode = Schema.AccessMode.READ_ONLY, nullable = true)
    List<Long> sourceHisIds;

    /**
     * Tạo LotDetail từ LotActionInfo và LotMaster
     */
    /*public static LotHistory createFromMaster(RequestContext context, LotActionInfo info, LotMaster master) {
        return createFromMaster(context, info, null, null, master);
    }*/

    /**
     * Tạo LotDetail từ LotActionInfo, parent info và LotMaster
     */
    public static LotHistory createFromMaster(RequestContext context, LotActionInfo info, String parentType, Long parentId, LotMaster master) {
        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(info.getCommand())
                .type(info.getType())
                .transCode(master.getTransCode())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .totalAmount(master.getTotalAmount())
                .lotId(master.getId())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(master.getAvailable())
                .itemId(master.getItemId())
                .siteId(master.getSiteId())
                .warehouseId(master.getWarehouseId())
                .locationId(master.getLocationId())
                .unitCost(master.getUnitCost())
                .unit(master.getUnit())
                .parentType(parentType)
                .parentId(parentId)
                .build();
    }

    /**
     * Tạo nhiều LotDetail từ LotActionInfo, source và list masters
     */
    /*public static List<LotHistory> createFromMaster(RequestContext context, LotActionInfo info, LotMaster source, List<LotMaster> masters) {
        return masters.stream().map(item -> createFromMaster(context, info, source.getClass().getSimpleName(), source.getId(), item)).toList();
    }*/

    /**
     * Tạo nhiều LotDetail từ LotActionInfo, source và list masters
     */
    public static LotHistory transfer(RequestContext context, BigDecimal quantity, BigDecimal unitCost, LotActionInfo info, LotMaster source) {
        BigDecimal totalAmount = quantity.multiply(unitCost != null ? unitCost : BigDecimal.ZERO);
        LotHistory lotDetail = createFromMaster(context, info, source.getClass().getSimpleName(), source.getId(), source);
        lotDetail.setQuantity(quantity);
        lotDetail.setUnitCost(unitCost);
        lotDetail.setTotalAmount(totalAmount);
        return lotDetail;
    }

    private static LotHistory createHistory(
            RequestContext context,
            LotActionInfo info,
            LotMaster lot,
            LotMaster parent,
            BigDecimal quantity,
            BigDecimal available,
            String description
    ) {
        // boolean increase = ApplicationConstants.Command.INCREASE.name().equals(info.getCommand());
        BigDecimal newQty = quantity;
        BigDecimal unitCost = lot.getUnitCost() != null ? lot.getUnitCost() : BigDecimal.ZERO;
        BigDecimal totalAmount = newQty.multiply(unitCost);

        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invHeaderId(lot.getInvHeaderId())
                .invTransactionId(lot.getInvTransactionId())
                .action(info.getAction())
                .command(info.getCommand())
                .type(info.getType())
                .transCode(lot.getTransCode())
                .transType(lot.getTransType())
                .lotId(lot.getId())
                .transDate(context.getRequestTime())
                .quantity(newQty)
                .available(available)
                .itemId(lot.getItemId())
                .siteId(lot.getSiteId())
                .warehouseId(lot.getWarehouseId())
                .locationId(lot.getLocationId())
                .unitCost(lot.getUnitCost())
                .totalAmount(totalAmount)
                .unit(lot.getUnit())
                .parentType(parent.getClass().getSimpleName())
                .parentId(parent.getId())
                .transactionRef(parent.getCode())
                .description(description)
                .week(DateUtils.getWeekCurrent())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    public static LotHistory createSplitHistory(
            RequestContext context,
            LotActionInfo info,
            LotMaster sourceLot,
            BigDecimal quantity,
            BigDecimal available
    ) {
        String description = "HISTORY_CREATE_BY: SOURCE: " + sourceLot.getCode();
        Map<String, Object> oldData = buildOldData(sourceLot);

        LotHistory history = createHistory(context, info, sourceLot, sourceLot, quantity, available, description);
        history.setOldData(oldData);
        return history;
    }

    public static LotHistory createSplitHistory(
            RequestContext context,
            LotActionInfo info,
            LotMaster sourceLot,
            LotMaster targetLot,
            BigDecimal quantity
    ) {
        String description = String.format(
                "HISTORY_CREATE_BY: SOURCE: %s, TARGET: %s",
                sourceLot.getCode(),
                targetLot.getCode()
        );
        return createHistory(context, info, targetLot, sourceLot, quantity, quantity, description);
    }

    public static LotHistory createHistory(
            RequestContext context,
            LotActionInfo info,
            LotMaster sourceLot,
            String descriptionPrefix
    ) {
        boolean increase = Objects.equals(ApplicationConstants.Command.INCREASE.name(), info.getCommand());
        BigDecimal factor = increase ? BigDecimal.ONE : BigDecimal.ONE.negate();

        BigDecimal quantity = sourceLot.getAvailable().multiply(factor);
        BigDecimal unitCost = sourceLot.getUnitCost();
        BigDecimal totalAmount = quantity.multiply(unitCost);

        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(info.getCommand())
                .type(info.getType())
                .transCode(sourceLot.getTransCode())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .lotId(sourceLot.getId())
                .quantity(quantity)
                .itemId(sourceLot.getItemId())
                .siteId(sourceLot.getSiteId())
                .warehouseId(sourceLot.getWarehouseId())
                .locationId(sourceLot.getLocationId())
                .unitCost(unitCost)
                .totalAmount(totalAmount)
                .unit(sourceLot.getUnit())
                .parentType(sourceLot.getClass().getSimpleName())
                .parentId(sourceLot.getId())
                .transactionRef(sourceLot.getCode())
                .description(descriptionPrefix + sourceLot.getCode())
                .build();
    }

    public static LotHistory createHistoryIns(
            RequestContext context,
            LotActionInfo info,
            LotMaster sourceLot
    ) {
        return createHistory(context, info, sourceLot, "HISTORY_CREATE_BY: ");
    }

    /*public static LotHistory createHistoryDes(
            RequestContext context,
            LotActionInfo info,
            LotMaster sourceLot
    ) {
        return createHistory(context, info, sourceLot, "HISTORY_OLD_CREATE_BY: ");
    }*/

    /**
     * Tạo LotDetail cho thao tác gộp lot (merge)
     *
     * @param context   RequestContext
     * @param info      LotActionInfo với action MERGE
     * @param sourceLot Lot nguồn bị gộp
     * @param targetLot Lot đích được gộp vào
     * @param quantity  Số lượng được gộp
     * @return LotDetail cho thao tác gộp
     */
    /*public static LotHistory createMergeDetail(RequestContext context, LotActionInfo info, LotMaster sourceLot, LotMaster targetLot, Double quantity) {
        BigDecimal totalAmount = BigDecimal.valueOf(quantity).multiply(BigDecimal.valueOf(sourceLot.getUnitCost()));
        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(info.getCommand())
                .type(info.getType())
                .transCode(sourceLot.getTransCode())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotId(sourceLot.getId())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(quantity)
                .itemId(sourceLot.getItemId())
                .unitCost(sourceLot.getUnitCost())
                .totalAmount(totalAmount)
                .unit(sourceLot.getUnit())
                .parentType(targetLot.getClass().getSimpleName())
                .parentId(targetLot.getId())
                .transactionRef("MERGE_TO_" + targetLot.getCode())
                .build();
    }*/

    /**
     * Tạo LotDetail cho thao tác tách lot (split)
     *
     * @param context   RequestContext
     * @param info      LotActionInfo với action SPLIT
     * @param sourceLot Lot nguồn bị tách
     * @param targetLot Lot đích được tách ra
     * @param quantity  Số lượng được tách
     * @return LotDetail cho thao tác tách
     */
    /*public static LotHistory createSplitDetail(RequestContext context, LotActionInfo info, LotMaster sourceLot, LotMaster targetLot, Double quantity) {
        BigDecimal totalAmount = BigDecimal.valueOf(quantity).multiply(BigDecimal.valueOf(sourceLot.getUnitCost()));
        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(info.getCommand())
                .type(info.getType())
                .transCode(targetLot.getTransCode())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotId(targetLot.getId())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(quantity)
                .itemId(sourceLot.getItemId())
                .unitCost(sourceLot.getUnitCost())
                .totalAmount(totalAmount)
                .unit(sourceLot.getUnit())
                .parentType(targetLot.getClass().getSimpleName())
                .parentId(targetLot.getId())
                .transactionRef(targetLot.getCode())
                .build();
    }*/

    /**
     * Tạo LotDetail cho thao tác điều chuyển lot (transfer)
     *
     * @param context     RequestContext
     * @param info        LotActionInfo với action TRANSFER
     * @param sourceLot   Lot nguồn bị điều chuyển
     * @param targetLot   Lot đích được điều chuyển đến
     * @param quantity    Số lượng được điều chuyển
     * @param newUnitCost Giá đơn vị mới (nếu có)
     * @return LotDetail cho thao tác điều chuyển
     */
    public static LotHistory createTransferDetail(RequestContext context, LotActionInfo info, LotMaster sourceLot, LotMaster targetLot, BigDecimal quantity, BigDecimal newUnitCost) {
        BigDecimal unitCost = newUnitCost != null ? newUnitCost : sourceLot.getUnitCost();
        BigDecimal totalAmount = quantity.multiply(unitCost);
        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(info.getCommand())
                .type(info.getType())
                .transCode(sourceLot.getTransCode())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotId(sourceLot.getId())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(quantity)
                .itemId(sourceLot.getItemId())
                .siteId(sourceLot.getSiteId())
                .warehouseId(sourceLot.getWarehouseId())
                .locationId(sourceLot.getLocationId())
                .unitCost(unitCost)
                .totalAmount(totalAmount)
                .unit(sourceLot.getUnit())
                .parentType(sourceLot.getClass().getSimpleName())
                .parentId(sourceLot.getId())
                .transactionRef("TRANSFER_TO_" + targetLot.getCode())
                .build();
    }

    /**
     * Tạo LotDetail cho thao tác điều chỉnh lot (adjustment)
     *
     * @param context  RequestContext
     * @param info     LotActionInfo với action ADJUSTMENT
     * @param lot      Lot được điều chỉnh
     * @param quantity Số lượng điều chỉnh (dương = tăng, âm = giảm)
     * @param reason   Lý do điều chỉnh
     * @return LotDetail cho thao tác điều chỉnh
     */
    public static LotHistory createAdjustmentDetail(RequestContext context,
                                                    LotActionInfo info,
                                                    LotMaster lot,
                                                    BigDecimal quantity,
                                                    String reason) {

        BigDecimal qty = quantity != null ? quantity : BigDecimal.ZERO;
        BigDecimal unitCost = lot.getUnitCost() != null ? lot.getUnitCost() : BigDecimal.ZERO;

        BigDecimal totalAmount = qty.abs().multiply(unitCost);

        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(qty.compareTo(BigDecimal.ZERO) > 0
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .type(info.getType())
                .transCode(lot.getTransCode())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotId(lot.getId())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(qty.abs())
                .itemId(lot.getItemId())
                .siteId(lot.getSiteId())
                .warehouseId(lot.getWarehouseId())
                .locationId(lot.getLocationId())
                .unitCost(unitCost)
                .totalAmount(totalAmount)
                .unit(lot.getUnit())
                .parentType(lot.getClass().getSimpleName())
                .parentId(lot.getId())
                .transactionRef("ADJUSTMENT_" + reason)
                .build();
    }

    /**
     * Tạo LotDetail cho thao tác đóng lot (close)
     *
     * @param context RequestContext
     * @param info    LotActionInfo với action CLOSE
     * @param lot     Lot được đóng
     * @param reason  Lý do đóng lot
     * @return LotDetail cho thao tác đóng lot
     */
    public static LotHistory createCloseDetail(RequestContext context, LotActionInfo info, LotMaster lot, String reason) {
        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(ApplicationConstants.Command.DECREASE.name())
                .type(info.getType())
                .transCode(lot.getTransCode())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotId(lot.getId())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(lot.getAvailable())
                .itemId(lot.getItemId())
                .siteId(lot.getSiteId())
                .warehouseId(lot.getWarehouseId())
                .locationId(lot.getLocationId())
                .unitCost(lot.getUnitCost())
                .totalAmount(lot.getTotalAmount())
                .unit(lot.getUnit())
                .parentType(lot.getClass().getSimpleName())
                .parentId(lot.getId())
                .description(reason)
                .transactionRef("CLOSE_")
                .build();
    }

    public static LotHistory buildHistory(
            RequestContext context, LotMaster lotMaster, LotMaster oldLotMaster,
            InvHeader invHeader, LotActionInfo lotAction, BigDecimal quantity
    ) {
        Map<String, Object> oldData = buildOldData(oldLotMaster);
        LotHistory history = build(context, lotMaster, invHeader, lotAction, quantity);
        history.setOldData(oldData);
        return history;
    }

    public static LotHistory buildHistory(
            RequestContext context, LotMaster lotMaster,
            InvHeader invHeader, LotActionInfo lotAction
    ) {
        return build(context, lotMaster, invHeader, lotAction, lotMaster.getAvailable());
    }

    public static LotHistory buildHistory(
            RequestContext context, LotMaster lotMaster,
            InvHeader invHeader, LotActionInfo lotAction, BigDecimal quantity
    ) {
        return build(context, lotMaster, invHeader, lotAction, quantity);
    }

    public static LotHistory build(
            RequestContext context, LotMaster lotMaster,
            InvHeader invHeader, LotActionInfo lotAction, BigDecimal quantity
    ) {
        LotHistory history = LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .lotId(lotMaster.getId())
                .itemId(lotMaster.getItemId())
                .siteId(lotMaster.getSiteId())
                .warehouseId(lotMaster.getWarehouseId())
                .locationId(lotMaster.getLocationId())
                .locationType(lotMaster.getLocationType())
                .parentId(lotMaster.getId())
                .parentType(LotMaster.class.getSimpleName())
                .invHeaderId(Optional.ofNullable(lotMaster.getInvHeaderId()).orElse(invHeader.getId()))
                .invTransactionId(lotMaster.getInvTransactionId())
                .type(invHeader.getTransType())
                .transCode(invHeader.getTransCode())
                .transType(invHeader.getTransType())
                .transDate(invHeader.getTransDate())
                .unitCost(lotMaster.getUnitCost())
                .unit(lotMaster.getUnit())
                .action(lotAction.getAction())
                .command(lotAction.getCommand())
                .week(DateUtils.getWeekCurrent())
                .isNew(true)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATE_ACTIVE)
                .build();

        if (ObjectUtils.isEmpty(lotMaster.getUnitCost())) {
            BigDecimal unitCost =
                    Optional.ofNullable(lotMaster.getTotalAmount())
                            .orElse(BigDecimal.ZERO)
                            .divide(
                                    Optional.ofNullable(lotMaster.getQuantity()).orElse(BigDecimal.ONE),
                                    MathContext.DECIMAL128
                            );

            lotMaster.setUnitCost(unitCost);
            history.setUnitCost(unitCost);
        }

        // Quantity: Neu giam thi doi dau
        history.setQuantity(quantity);
        history.setAvailable(lotMaster.getAvailable());

        // Total amount = available * unitCost
        history.setTotalAmount(history.getQuantity().multiply(lotMaster.getUnitCost() != null ? lotMaster.getUnitCost() : BigDecimal.ZERO));

        return history;
    }

    public static Map<String, Object> buildOldData(LotMaster entity) {
        Map<String, Object> oldData = new HashMap<>();

        // Them vao History cu
        oldData.put("id", entity.getId());
        oldData.put("available", entity.getAvailable());
        oldData.put("unitCost", entity.getUnitCost());
        oldData.put("totalAmount", entity.getTotalAmount());
        oldData.put("invHeaderId", entity.getInvHeaderId());
        oldData.put("invTransactionId", entity.getInvTransactionId());

        return oldData;
    }

}
