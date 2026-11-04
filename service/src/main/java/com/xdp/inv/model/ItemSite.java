package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_item_site_company_site_item",
                        columnNames = {"companyId", "siteId", "itemId"}
                )
        },
        indexes = {
                @Index(name = "item_site_idx_item_id", columnList = "companyId, itemId"),
                @Index(name = "item_site_idx_site_id", columnList = "companyId, siteId"),
                @Index(name = "item_site_idx_item_site_id", columnList = "companyId, itemId, siteId"),
                @Index(name = "item_site_idx_type", columnList = "companyId, type"),
                @Index(name = "item_site_idx_status", columnList = "companyId, status"),
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSite extends PersistableEntity<Long> {

    // Các @Index trong @Table phục vụ tra cứu; UNIQUE giữ khóa company/site/item hiện hữu.
    // Quy tắc site_id=0 không được đứng chung site_id>0 trong một company là ràng buộc EXCLUDE,
    // không thể biểu diễn bằng @Index hoặc @UniqueConstraint thông thường. Flyway V20261031_01
    // tạo ràng buộc này cùng index GiST, nên không khai báo thêm một index trùng tên trong entity.
    // Ràng buộc áp dụng cả khác Item/status/type; schema chỉ sinh từ JPA chưa có hàng rào EXCLUDE này.

    /*
     * SQL tra cứu cho index/ràng buộc mà @Index không biểu diễn được (Flyway là nơi thực thi duy nhất).
     * PostgreSQL tự tạo index GiST cùng tên khi ADD CONSTRAINT EXCLUDE; không CREATE INDEX trùng lần nữa.
     * Phải chạy preflight và CHECK khóa nhận diện trong V20261031_01 trước; không gộp/xóa tồn để vượt lỗi.
     *
     * ALTER TABLE scm_inv_service.item_site
     *     ADD CONSTRAINT ex_item_site_company_pricing_scope
     *     EXCLUDE USING gist (
     *         (numrange(company_id::numeric, company_id::numeric, '[]')) WITH &&,
     *         (CASE WHEN site_id = 0 THEN int4range(0, 1, '[)')
     *               ELSE int4range(1, 2, '[)') END) WITH -|-
     *     );
     *
     * Điểm company trùng nhau + hai khoảng cấp giá liền kề => chặn COMPANY và SITE đứng chung.
     * Cùng cấp vẫn được nhiều hàng/nhà máy/trạng thái; UNIQUE hiện hữu giữ khóa company/site/item.
     */

    @Id
    // @IdSnowflake
    Long id;

    @Column(nullable = false)
    Long siteId;

    @Column(nullable = false)
    Long itemId;

    @Column(precision = 38, scale = 6)
    BigDecimal unitCost;

    @Column(precision = 38, scale = 6)
    BigDecimal lastCost;

    @Column(precision = 38, scale = 6)
    BigDecimal averageCost;

    @Column(precision = 38, scale = 6)
    BigDecimal standardCost;

    String unit;

    @Column(precision = 38, scale = 6)
    BigDecimal available;

    String type; // Type từ lot (available, po, so, etc.)

    String description;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

    public static ItemSite of(RequestContext context, Long siteId, Long itemId, String unit) {
        return ItemSite.builder()
                .companyId(context.getCompanyId())
                .id(SnowflakeId.getInstance().nextId())
                .siteId(siteId)
                .itemId(itemId)
                .unit(unit)
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_APPROVED)
                .isNew(true)
                .build();
    }

}
