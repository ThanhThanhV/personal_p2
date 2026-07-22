package com.xdp.inv.wms.request.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

/**
 * Entity đại diện cho Header của Yêu cầu Kho WMS (Layer 3 - Request Planning Layer).
 * Áp dụng cho các loại: REQ-GR, REQ-GI, REQ-TRN, REQ-ADJ.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_request_header", indexes = {
        @Index(name = "idx_wms_req_hdr_company", columnList = "companyId"),
        @Index(name = "idx_wms_req_hdr_ref", columnList = "companyId, refType, refCode"),
        @Index(name = "idx_wms_req_hdr_code", columnList = "companyId, code")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsRequestHeader extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false, length = 50, unique = true)
    String code;

    @Column(nullable = false, length = 20)
    String type;

    @Column(name = "ref_type", length = 20)
    String refType;

    @Column(name = "ref_code", length = 50)
    String refCode;

    @Column(name = "org_id")
    Long orgId;

    @Column(name = "supplier", length = 50)
    String supplier;

    @Column(columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant expectedDate;

    @Column(columnDefinition = "text")
    String description;

    @Column(name = "cate_request_id")
    Long cateRequestId;

    public static WmsRequestHeader of(RequestContext context, String code, String type, String refType, String refCode) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return WmsRequestHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(code)
                .type(type)
                .refType(refType)
                .refCode(refCode)
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }

    public static WmsRequestHeader of(RequestContext context, WmsRequestHeaderDTO dto) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        return WmsRequestHeader.builder()
                .id(dto.getId() != null ? dto.getId() : SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(dto.getCode())
                .type(dto.getType())
                .refType(dto.getRefType() != null ? dto.getRefType() : ApplicationConstants.WmsRefType.MANUAL.getCode())
                .refCode(dto.getRefCode())
                .orgId(dto.getOrgId())
                .supplier(dto.getSupplier())
                .expectedDate(dto.getExpectedDate())
                .description(dto.getDescription())
                .cateRequestId(dto.getCateRequestId())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }
}
