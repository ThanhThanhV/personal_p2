package com.xdp.inv.model;

import com.xdp.inv.integration.CatalogCoexistenceListener;
import jakarta.persistence.EntityListeners;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.AttributeDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants.DataType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Type;

import java.util.ArrayList;
import java.util.List;

@EntityListeners(CatalogCoexistenceListener.class)
@Entity
@Data
@SuperBuilder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "attribute_define",
        indexes = {
                @Index(name = "attribute_define_idx", columnList = "companyId, code"),
        }
)
@IdClass(Identity.class)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class Attribute extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    Long categoryId;
    String code;
    String name;

    @Enumerated(EnumType.STRING)
    DataType dataType;

    @Type(JsonType.class)
    @Column(columnDefinition = "jsonb")
    List<Object> values;

    public static Attribute create(RequestContext context, Long categoryId, AttributeDTO dto) {
        return Attribute.builder()
                .id(SnowflakeId.getInstance().nextId())
                .categoryId(categoryId)
                .code(dto.getCode())
                .name(dto.getName())
                .dataType(dto.getDataType())
                .values(copy(dto.getValues()))
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .createDate(context.getRequestTime())
                .updateBy(context.getRequester())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    public void update(RequestContext context, AttributeDTO dto) {
        this.setName(dto.getName());
        this.setDataType(dto.getDataType());
        this.setValues(copy(dto.getValues()));
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(dto.getStatus() == null ? Constants.ENTITY_INACTIVE : dto.getStatus());
    }

    private static List<Object> copy(List<Object> values) {
        return values == null ? new ArrayList<>() : new ArrayList<>(values);
    }

}
