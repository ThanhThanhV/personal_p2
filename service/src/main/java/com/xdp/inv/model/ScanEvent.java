package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.ScanEventDTO;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Entity
@Data
@SuperBuilder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "scan_event",
        indexes = {
                @Index(name = "scan_event_idx", columnList = "companyId, code"),
                @Index(name = "scan_event_idx_header_id_state", columnList = "companyId, headerId, state"),
        }
)
@IdClass(Identity.class)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ScanEvent extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    @Column(name = "header_id", nullable = false)
    Long headerId;

    // Ma barcode / QR
    @Column(nullable = false)
    String code;

    // Loai event
    @Column(name = "event_type", nullable = false)
    String eventType;

    @Builder.Default
    @Column(nullable = false)
    String state = ApplicationConstants.STATE.NEW.name();

    public static ScanEvent create(RequestContext context, ScanEventDTO dto) {
        return ScanEvent.builder()
                .id(SnowflakeId.getInstance().nextId())
                .headerId(dto.getHeaderId())
                .code(dto.getCode())
                .eventType(dto.getEventType())
                .state(dto.getState())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .createDate(context.getRequestTime())
                .updateBy(context.getRequester())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    public void markProcessed(RequestContext context) {
        this.setState(ApplicationConstants.STATE.PROCESSED.name());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public void update(RequestContext context, ScanEventDTO dto) {
        this.setState(dto.getState());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(dto.getStatus() == null ? Constants.ENTITY_INACTIVE : dto.getStatus());
    }

}