package com.xdp.inv.wms.request.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Snapshot dòng điều chỉnh, lưu tại {@code wms_outbound_amendment_line}.
 *
 * <p>Thuộc một {@link WmsOutboundAmendment}. Dòng đã có giữ requestLineId và
 * số lượng tại lúc đề nghị; dòng mới chưa có requestLineId, oldQuantity bằng 0.
 * Khi duyệt tạo dòng mới thành công, service gán lại ID WmsRequestLine vào
 * requestLineId để truy vết. Vì vậy không dùng riêng null/non-null sau duyệt
 * để kết luận đây vốn là dòng mới hay dòng cũ.</p>
 *
 * <p>Chỉ lưu đề nghị, không là reservation hay phân bổ lô thực lấy. Khi duyệt,
 * service áp dụng newQuantity, kiểm tra phần đã claim và điều chỉnh tồn giữ.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_outbound_amendment_line", indexes = {
        @Index(
                name = "wms_out_amendment_line_idx_header",
                columnList = "companyId,amendmentId"
        )
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsOutboundAmendmentLine extends PersistableEntity<Long> {

    @Id
    Long id;

    /** Đầu phiếu điều chỉnh trong cùng companyId. */
    @Column(nullable = false)
    Long amendmentId;

    /** Dòng nhu cầu gốc; dòng bổ sung chỉ được gán ID sau khi duyệt tạo thành công. */
    Long requestLineId;

    /** Snapshot hàng và chiều tồn để tái hiện đề nghị, hoặc tạo dòng nhu cầu mới. */
    Long itemId;

    Long siteId;

    Long warehouseId;

    /** Vị trí của nhu cầu/bucket; không phải kết quả quét vị trí Picking. */
    Long locationId;

    /** Ràng buộc lô của nhu cầu; null với REQ-GI tự chọn lô khi lập Picking. */
    Long lotId;

    @Column(length = 20)
    String unit;

    /** Lượng nhu cầu tại lúc lập đề nghị; không đọc lại từ request khi hiển thị. */
    @Column(nullable = false)
    BigDecimal oldQuantity;

    /** Tổng nhu cầu muốn áp dụng, không phải lượng cộng thêm. */
    @Column(nullable = false)
    BigDecimal newQuantity;

    /** newQuantity - oldQuantity; có dấu để phân biệt tăng/giảm nhu cầu. */
    @Column(nullable = false)
    BigDecimal deltaQuantity;

    @Column(columnDefinition = "TEXT")
    String description;

    /** Chụp nhu cầu của dòng đã có; không thay đổi trực tiếp dòng nguồn. */
    public static WmsOutboundAmendmentLine existing(
            RequestContext context,
            WmsOutboundAmendment amendment,
            WmsRequestLine source,
            BigDecimal newQuantity,
            String description
    ) {
        return base(
                context,
                amendment,
                source.getId(),
                source.getItemId(),
                source.getSiteId(),
                source.getWarehouseId(),
                source.getLocationId(),
                source.getLotId(),
                source.getUnit(),
                source.getReqQuantity(),
                newQuantity,
                description
        );
    }

    /** Ghi đề nghị bổ sung dòng, chờ đến lúc duyệt mới tạo WmsRequestLine. */
    public static WmsOutboundAmendmentLine newLine(
            RequestContext context,
            WmsOutboundAmendment amendment,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long lotId,
            String unit,
            BigDecimal newQuantity,
            String description
    ) {
        return base(
                context,
                amendment,
                null,
                itemId,
                siteId,
                warehouseId,
                locationId,
                lotId,
                unit,
                BigDecimal.ZERO,
                newQuantity,
                description
        );
    }

    private static WmsOutboundAmendmentLine base(
            RequestContext context,
            WmsOutboundAmendment amendment,
            Long requestLineId,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long lotId,
            String unit,
            BigDecimal oldQuantity,
            BigDecimal newQuantity,
            String description
    ) {
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        return WmsOutboundAmendmentLine.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .amendmentId(amendment.getId())
                .requestLineId(requestLineId)
                .itemId(itemId)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .locationId(locationId)
                .lotId(lotId)
                .unit(unit)
                .oldQuantity(oldQuantity)
                .newQuantity(newQuantity)
                .deltaQuantity(newQuantity.subtract(oldQuantity))
                .description(description)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createBy(requester)
                .updateBy(requester)
                .createDate(now)
                .modifiedDate(now)
                .isNew(true)
                .build();
    }
}
