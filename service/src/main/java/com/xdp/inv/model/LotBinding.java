package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Entity
@Table(name = "lot_binding", indexes = {
        @Index(name = "lot_binding_uq_catalog_scope",
                columnList = "companyId, lotCatalogId", unique = true),
        @Index(name = "lot_binding_idx_storage",
                columnList = "companyId, itemId, siteId, warehouseId, locationId, status"),
        // Phục vụ resolve binding chính xác trong lúc duyệt GR MANUAL.
        @Index(name = "lot_binding_idx_exact_active",
                columnList = "companyId, lotCatalogId, itemId, siteId, warehouseId, locationId, bindingLevel, state, status")
})
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(name = "LotBinding", description = "Ánh xạ mã lô catalog vào chiều tồn kho thực tế")
public class LotBinding extends PersistableEntity<Long> {
    @Id
    @Schema(description = "ID binding")
    Long id;

    @Column(nullable = false)
    @Schema(description = "ID mã lô catalog")
    Long lotCatalogId;

    @Column(nullable = false)
    @Schema(description = "ID Item sở hữu mã lô tại binding này")
    Long itemId;

    @Column(nullable = false)
    @Schema(description = "ID Site")
    Long siteId;

    @Column(nullable = false)
    @Schema(description = "ID Warehouse")
    Long warehouseId;

    @Column(nullable = false, length = 20)
    @Schema(description = "Cấp binding", allowableValues = {"WAREHOUSE", "LOCATION"})
    String bindingLevel;

    @Schema(description = "ID Location; chỉ có ở binding LOCATION độc lập", nullable = true)
    Long locationId;

    @Column(length = 20)
    @Schema(description = "Loại nghiệp vụ sử dụng mã lần đầu", example = "GR")
    String firstSourceType;

    @Schema(description = "ID chứng từ sử dụng mã lần đầu")
    Long firstHeaderId;
    @Schema(description = "ID dòng giao dịch sử dụng mã lần đầu")
    Long firstTransactionId;
    @Schema(description = "Thời điểm sử dụng lần đầu")
    Instant firstUsedAt;
    @Schema(description = "Thời điểm sử dụng gần nhất")
    Instant lastUsedAt;

    @Column(nullable = false, length = 20)
    @Schema(description = "Trạng thái binding", allowableValues = {"ACTIVE", "INACTIVE"})
    String state;
}
