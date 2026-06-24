package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "workflow_config_uniq", columnList = "companyId, entity, type", unique = true)
})
@JsonIgnoreProperties(ignoreUnknown = true)
@Deprecated
public class WorkflowConfig extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    private String entity;
    private String type;
    private String workflowCode;

    public static WorkflowConfig of(RequestContext context, WorkflowConfig config) {
        Instant now = context.getRequestTime();

        return WorkflowConfig.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(now)
                .modifiedDate(now)
                .entity(config.getEntity())
                .type(config.getType())
                .workflowCode(config.getWorkflowCode())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }
}
