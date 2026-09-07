package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Entity
@Table(name = "serial")
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Serial extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "serial_code", nullable = false)
    private String serialCode;

    @Column(name = "supplier_serial", nullable = false)
    private  String supplierSerial;

    public static Serial of(RequestContext context, InvTransaction transaction, String serialCode){
        Serial serial = new Serial();
        serial.setId(SnowflakeId.getInstance().nextId());
        serial.setCompanyId(context.getCompanyId());
        serial.setItemId(transaction.getItemId());
        serial.setSerialCode(serialCode);
        return serial;
    }
}
