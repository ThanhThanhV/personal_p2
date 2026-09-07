/*
package com.xdp.inv.wms.operation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsSerial extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "serial_code", nullable = false)
    private String serialCode;

    @Column(name = "supplier_serial", nullable = false)
    private  String supplierSerial;

    public static WmsSerial of(RequestContext context, InvTransaction transaction, String serialCode){
        WmsSerial serial = new WmsSerial();
        serial.setId(SnowflakeId.getInstance().nextId());
        serial.setCompanyId(context.getCompanyId());
        serial.setItemId(transaction.getItemId());
        serial.setSerialCode(serialCode);
        return serial;
    }
}
*/
