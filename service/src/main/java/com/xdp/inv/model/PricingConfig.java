package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.config.PricingConfigDTO;
import com.xdp.inv.dto.request.PricingConfigRequest;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table()
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class PricingConfig extends PersistableEntity<Long> {
    @Id
    @IdSnowflake
    Long id;
    String configType; //COMPANY/SITE/WAREHOUSE/LOT
    String period;
    Instant effectiveFrom;
    Instant effectiveTo;

    public PricingConfigDTO toDTO(){
        return PricingConfigDTO.builder()
                .id(getId())
                .configType(getConfigType())
                .period(getPeriod())
                .effectiveFrom(getEffectiveFrom())
                .effectiveTo(getEffectiveTo())
                .status(getStatus())
                .build();
    }

    public void updateFrom(PricingConfigRequest request){
        this.setStatus(request.getStatus());
        this.setEffectiveFrom(request.getEffectiveFrom());
        this.setEffectiveTo(request.getEffectiveTo());
        this.setPeriod(DateTimeFormatter
                .ofPattern("yyyyMM")
                .withZone(DateUtils.DEFAULT_ZONE_ID)
                .format(request.getEffectiveTo()));
    }
}
