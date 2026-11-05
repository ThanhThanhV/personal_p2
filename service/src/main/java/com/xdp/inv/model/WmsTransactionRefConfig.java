package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(
        name = "wms_transaction_ref_config",
        indexes = {
                @Index(name = "idx_wms_tx_ref_config", columnList = "companyId, wmsConfigId, categoryType")
        },
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_wms_tx_ref_config", columnNames = {"companyId", "wmsConfigId", "categoryType", "transCode"})
        }
)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTransactionRefConfig extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    @Column(name = "wms_config_id", nullable = false)
    Long wmsConfigId;

    @Column(name = "category_type", nullable = false, length = 50)
    String categoryType;

    @Column(name = "trans_code", nullable = false, length = 50)
    String transCode;

    @Column(name = "trans_name", length = 255)
    String transName;

    @Column(name = "ref_sources", nullable = false, length = 255)
    @Builder.Default
    String refSources = "";

}

