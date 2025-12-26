package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.util.Date;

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
public class WorkflowConfig extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private String entity;
    private String type;
    private String workflowCode;

    public static WorkflowConfig of(RequestContext context, WorkflowConfig config) {
        return WorkflowConfig.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(new Date())
                .modifiedDate(new Date())
                .entity(config.getEntity())
                .type(config.getType())
                .workflowCode(config.getWorkflowCode())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }
}
