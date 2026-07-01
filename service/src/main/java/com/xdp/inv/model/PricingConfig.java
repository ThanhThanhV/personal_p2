package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.config.PricingConfigDTO;
import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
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
    String configType; //COMPANY/SITE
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

    public void updateFrom(PricingConfigData request){
        this.setStatus(request.getConfig().getStatus());
        this.setEffectiveFrom(request.getConfig().getEffectiveFrom());
        this.setEffectiveTo(request.getConfig().getEffectiveTo());
        this.setPeriod(request.getConfig().getPeriod());
    }
}
