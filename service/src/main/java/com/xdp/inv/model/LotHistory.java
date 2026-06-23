package com.xdp.inv.model;

// import com.fasterxml.jackson.annotation.JsonFormat;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.LotActionInfo;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import io.hypersistence.utils.hibernate.type.array.ListArrayType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;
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
@Table(
        name = "lot_history",
        indexes = {
                @Index(
                        name = "lot_history_idx_main",
                        columnList = "companyId, transDate, siteCode, warehouseCode, itemCode"
                ),
                @Index(
                        name = "lot_history_idx_lot_master",
                        columnList = "companyId, lotCode, transDate"
                ),
                @Index(
                        name = "lot_history_idx_stock_key",
                        columnList = "companyId, itemCode, siteCode, warehouseCode, locationCode"
                ),
                @Index(
                        name = "lot_history_idx_item",
                        columnList = "companyId, itemCode, transDate"
                ),
                @Index(
                        name = "lot_history_idx_warehouse",
                        columnList = "companyId, warehouseCode, transDate"
                ),
                @Index(
                        name = "lot_history_idx_location",
                        columnList = "companyId, warehouseCode, locationCode, transDate"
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
public class LotHistory extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    Long invHeaderId;

    Long invTransactionId;

    @Deprecated
    Long lotMasterId;

    String lotCode;

    @Deprecated
    Long itemId;

    String itemCode;

    @Deprecated
    Long siteId;

    String siteCode;

    @Deprecated
    Long warehouseId;

    String warehouseCode;

    @Deprecated
    Long locationId;

    String locationCode;

    String locationType;

    // Ngày giao dịch
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant transDate;

    String transCode;

    String transType;

    String action;

    String command;

    String type;

    @Column(columnDefinition = "text")
    String description;

    // So luong
    Double quantity;

    // Kha dung
    Double available;

    String transactionRef;

    // Đơn vị tính
    String unit;

    // Giá
    Double unitCost;

    // Total amount = unitCost * quantity
    BigDecimal totalAmount;

    // Quản lý lô gốc
    String parentType;

    Long parentId;

    String week;

    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> oldData;

    @Type(ListArrayType.class)
    @Column(name = "source_his_ids", columnDefinition = "bigint[]")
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
                .lotMasterId(master.getId())
                .lotCode(master.getCode())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(master.getAvailable())
                .itemId(master.getItemId())
                .itemCode(master.getItemCode())
                .siteId(master.getSiteId())
                .siteCode(master.getSiteCode())
                .warehouseId(master.getWarehouseId())
                .warehouseCode(master.getWarehouseCode())
                .locationId(master.getLocationId())
                .locationCode(master.getLocationCode())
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
    public static LotHistory transfer(RequestContext context, Double quantity, Double unitCost, LotActionInfo info, LotMaster source) {
        BigDecimal totalAmount = BigDecimal.valueOf(quantity).multiply(BigDecimal.valueOf(unitCost));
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
            Double quantity,
            Double available,
            String description
    ) {
        // boolean increase = ApplicationConstants.Command.INCREASE.name().equals(info.getCommand());
        BigDecimal newQty = BigDecimal.valueOf(quantity);
        BigDecimal unitCost = BigDecimal.valueOf(lot.getUnitCost());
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
                .lotMasterId(lot.getId())
                .lotCode(lot.getCode())
                .transDate(context.getRequestTime())
                .quantity(newQty.doubleValue())
                .available(available)
                .itemId(lot.getItemId())
                .itemCode(lot.getItemCode())
                .siteId(lot.getSiteId())
                .siteCode(lot.getSiteCode())
                .warehouseId(lot.getWarehouseId())
                .warehouseCode(lot.getWarehouseCode())
                .locationId(lot.getLocationId())
                .locationCode(lot.getLocationCode())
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
            Double quantity,
            Double available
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
            Double quantity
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
        int factor = increase ? 1 : -1;

        BigDecimal quantity = BigDecimal.valueOf(sourceLot.getAvailable() * factor);
        BigDecimal unitCost = BigDecimal.valueOf(sourceLot.getUnitCost());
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
                .lotMasterId(sourceLot.getId())
                .lotCode(sourceLot.getCode())
                .quantity(quantity.doubleValue())
                .itemId(sourceLot.getItemId())
                .itemCode(sourceLot.getItemCode())
                .siteId(sourceLot.getSiteId())
                .siteCode(sourceLot.getSiteCode())
                .warehouseId(sourceLot.getWarehouseId())
                .warehouseCode(sourceLot.getWarehouseCode())
                .locationId(sourceLot.getLocationId())
                .locationCode(sourceLot.getLocationCode())
                .unitCost(unitCost.doubleValue())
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
                .lotMasterId(sourceLot.getId())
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
                .lotMasterId(targetLot.getId())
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
    public static LotHistory createTransferDetail(RequestContext context, LotActionInfo info, LotMaster sourceLot, LotMaster targetLot, Double quantity, Double newUnitCost) {
        Double unitCost = newUnitCost != null ? newUnitCost : sourceLot.getUnitCost();
        BigDecimal totalAmount = BigDecimal.valueOf(quantity).multiply(BigDecimal.valueOf(unitCost));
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
                .lotMasterId(sourceLot.getId())
                .lotCode(sourceLot.getCode())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(quantity)
                .itemId(sourceLot.getItemId())
                .itemCode(sourceLot.getItemCode())
                .siteId(sourceLot.getSiteId())
                .siteCode(sourceLot.getSiteCode())
                .warehouseId(sourceLot.getWarehouseId())
                .warehouseCode(sourceLot.getWarehouseCode())
                .locationId(sourceLot.getLocationId())
                .locationCode(sourceLot.getLocationCode())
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
    public static LotHistory createAdjustmentDetail(RequestContext context, LotActionInfo info, LotMaster lot, Double quantity, String reason) {
        BigDecimal totalAmount = BigDecimal.valueOf(Math.abs(quantity)).multiply(BigDecimal.valueOf(lot.getUnitCost()));
        return LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .action(info.getAction())
                .command(quantity > 0 ? ApplicationConstants.Command.INCREASE.name() : ApplicationConstants.Command.DECREASE.name())
                .type(info.getType())
                .transCode(lot.getTransCode())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .lotMasterId(lot.getId())
                .lotCode(lot.getCode())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(Math.abs(quantity))
                .itemId(lot.getItemId())
                .itemCode(lot.getItemCode())
                .siteId(lot.getSiteId())
                .siteCode(lot.getSiteCode())
                .warehouseId(lot.getWarehouseId())
                .warehouseCode(lot.getWarehouseCode())
                .locationId(lot.getLocationId())
                .locationCode(lot.getLocationCode())
                .unitCost(lot.getUnitCost())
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
                .lotMasterId(lot.getId())
                .lotCode(lot.getCode())
                .transDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .quantity(lot.getAvailable())
                .itemId(lot.getItemId())
                .itemCode(lot.getItemCode())
                .siteId(lot.getSiteId())
                .siteCode(lot.getSiteCode())
                .warehouseId(lot.getWarehouseId())
                .warehouseCode(lot.getWarehouseCode())
                .locationId(lot.getLocationId())
                .locationCode(lot.getLocationCode())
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
            InvHeader invHeader, LotActionInfo lotAction, double quantity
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
            InvHeader invHeader, LotActionInfo lotAction, double quantity
    ) {
        return build(context, lotMaster, invHeader, lotAction, quantity);
    }

    public static LotHistory build(
            RequestContext context, LotMaster lotMaster,
            InvHeader invHeader, LotActionInfo lotAction, double quantity
    ) {
        LotHistory history = LotHistory.builder()
                .id(SnowflakeId.getInstance().nextId())
                .lotMasterId(lotMaster.getId())
                .lotCode(lotMaster.getCode())
                .itemId(lotMaster.getItemId())
                .itemCode(lotMaster.getItemCode())
                .siteId(lotMaster.getSiteId())
                .siteCode(lotMaster.getSiteCode())
                .warehouseId(lotMaster.getWarehouseId())
                .warehouseCode(lotMaster.getWarehouseCode())
                .locationId(lotMaster.getLocationId())
                .locationCode(lotMaster.getLocationCode())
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
                                    BigDecimal.valueOf(
                                            Optional.ofNullable(lotMaster.getQuantity()).orElse(1D)
                                    ),
                                    MathContext.DECIMAL128
                            );

            lotMaster.setUnitCost(unitCost.doubleValue());
            history.setUnitCost(unitCost.doubleValue());
        }

        // Quantity: Neu giam thi doi dau
        history.setQuantity(quantity);
        history.setAvailable(lotMaster.getAvailable());

        // Total amount = available * unitCost
        history.setTotalAmount(BigDecimal.valueOf(history.getQuantity() * lotMaster.getUnitCost()));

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
