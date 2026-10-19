package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Map;

/**
 * Cấu hình theo company và type, dùng chung cho nhiều nghiệp vụ.
 *
 * <p>WMS lưu profile với type {@code wms_config}. WmsConfigService đọc version,
 * effectiveFrom/effectiveTo trong config để chọn profile hiệu lực; không giả
 * định mỗi company chỉ có một row WMS vì có thể có nhiều phiên bản theo thời gian.</p>
 *
 * <p>Ba cờ enableRequestPlanning (nhu cầu), enableAllocation (giữ tồn) và
 * enableWarehouseLogistics (vận hành vị trí) độc lập. Config là profile hiện
 * hành; request/chứng từ giữ snapshot riêng để tiếp tục dùng chính sách đã chốt.
 * Thay profile không có nghĩa ghi đè snapshot của các phiếu đã phát sinh.</p>
 */
@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "config_idx_type", columnList = "companyId, type")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Config extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    /** Nhóm cấu hình trong company; WMS sử dụng giá trị wms_config. */
    String type;

    /**
     * Nội dung profile JSON. Với WMS: phiên bản/thời gian hiệu lực, ba cờ tầng,
     * chế độ sinh task, pickingLocationMode và chính sách xuất/đóng một phần.
     * Validation và chọn profile thuộc service, không nằm trong converter.
     */
    @Column(columnDefinition = "text")
    @Convert(converter = HashMapConverter.class)
    Map<String, Object> config;

}
