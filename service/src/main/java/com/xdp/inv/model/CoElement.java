package com.xdp.inv.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.CoElementDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class CoElement  extends PersistableEntity<Long> {
    @Id
    private Long id;
    private Long invTransactionId;
    private Long segmentId;
    private Long segmentValueId;

    public static CoElement of(RequestContext context, Long invoiceAccountId, CoElementDTO dto) {
        return CoElement.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .invTransactionId(invoiceAccountId)
                .segmentId(dto.getSegmentId())
                .segmentValueId(dto.getSegmentValueId())
                .build();
    }

    public void update(RequestContext context, CoElementDTO dto) {
        this.setSegmentId(dto.getSegmentId());
        this.setSegmentValueId(dto.getSegmentValueId());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

    public static CoElementDTO toDTO(CoElement entity) {
        return entity.toDto(CoElementDTO.class);
    }

    public CoElementDTO toDTO() {
        return toDTO(this);
    }
}
