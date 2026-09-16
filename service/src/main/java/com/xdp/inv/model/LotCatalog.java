package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Entity
@Table(name = "lot_catalog", indexes = {
        @Index(name = "lot_catalog_idx_eligible",
                columnList = "companyId, state, status, validFrom, validTo")
})
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(name = "LotCatalog", description = "Mã lô thủ công được khai báo trước và có khoảng thời gian hiệu lực chính xác đến giờ")
public class LotCatalog extends PersistableEntity<Long> {
    @Id
    @Schema(description = "ID mã lô danh mục", example = "20001")
    Long id;

    @Column(nullable = false, length = 100)
    @Schema(description = "Mã lô sẽ ghi vào LotMaster khi GR được duyệt", example = "FG-2026-09")
    String code;

    @Column(nullable = false, length = 100)
    @JsonIgnore
    @Schema(hidden = true, description = "Giá trị kỹ thuật dùng kiểm tra trùng mã")
    String normalizedCode;

    @Schema(description = "Tên hiển thị của mã lô", example = "Lô thành phẩm tháng 09/2026")
    String name;

    @Column(columnDefinition = "TEXT")
    @Schema(description = "Mô tả hoặc ghi chú")
    String description;

    @Column(nullable = false)
    @Schema(description = "Thời điểm bắt đầu hiệu lực, có bao gồm mốc này", example = "2026-09-01T00:00:00Z")
    Instant validFrom;

    @Column(nullable = false)
    @Schema(description = "Thời điểm kết thúc loại trừ; mã hợp lệ khi businessTime < validTo", example = "2026-10-01T00:00:00Z")
    Instant validTo;

    @Schema(description = "Thời điểm sản xuất tùy chọn", example = "2026-09-01T00:00:00Z")
    Instant manufacturedAt;

    @Schema(description = "Thời điểm hết hạn tùy chọn", example = "2027-09-01T00:00:00Z")
    Instant expiredAt;

    @Column(nullable = false, length = 20)
    @Schema(description = "Trạng thái vòng đời", allowableValues = {"DRAFT", "ACTIVE", "CLOSED", "INACTIVE"})
    String state;
}
