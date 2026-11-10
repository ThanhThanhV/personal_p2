package com.xdp.inv.model;

import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * Bản cấu hình HSD của Item tại một phiên bản, dùng truy vết khi cấu hình thay đổi.
 * Mỗi company/item/policyVersion có một bản ghi; ngày receipt nằm trên dòng giao dịch.
 * History được thêm cùng transaction Item, không sửa/xóa qua API nghiệp vụ.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "item_expiry_policy_history")
// Danh mục đã chuyển quyền sở hữu sang MD; giữ mapping cho truy vấn cũ chờ giai đoạn 2/4.
@Deprecated(forRemoval = true)
public class ItemExpiryPolicyHistory extends PersistableEntity<Long> {

    @Id
    private Long id;

    @Column(nullable = false)
    private Long itemId;

    @Column(nullable = false)
    private Long policyVersion;

    @Column(nullable = false)
    private Boolean expiryManaged;

    @Column(length = 30)
    private String expiryCalculationMethod;

    private Integer expiryDays;

    /**
     * Nguồn thay đổi: API, IMPORT, SYNC hoặc MIGRATION baseline.
     */
    @Column(nullable = false, length = 30)
    private String source;

    @Column(columnDefinition = "text")
    private String reason;
}
