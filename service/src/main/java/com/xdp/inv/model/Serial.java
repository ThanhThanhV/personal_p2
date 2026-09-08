package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType;
import jakarta.persistence.*;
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

    @Column(name = "item_id")
    private Long itemId;

    @Column(name = "item_code")
    private String itemCode;

    @Column(name = "serial_code")
    private String serialCode;

    @Column(name = "supplier_serial_code")
    private String supplierSerialCode;

    @Column(name = "source_type")
    private String sourceType;

    @Column(name = "source_transaction_id")
    private Long sourceTransactionId;

    @Column(name = "source_transaction_code")
    private String sourceTransactionCode;

    @Column(name = "state")
    private String state;

    public static Serial of(RequestContext context,
                               InvTransaction transaction,
                               Item item,
                               String serialCode,
                               String supplierSerialCode,
                               String state){
        Serial serial = new Serial();
        serial.setId(SnowflakeId.getInstance().nextId());
        serial.setCompanyId(context.getCompanyId());
        serial.setItemId(transaction.getItemId());
        serial.setItemCode(item.getCode());
        serial.setSerialCode(serialCode);
        serial.setSupplierSerialCode(supplierSerialCode);
        serial.setSourceTransactionId(transaction.getId());
        serial.setSourceTransactionCode(transaction.getCode());
        serial.setSourceType(Boolean.TRUE.equals(item.getSystemSerial())
                ? SerialSourceType.SYSTEM.getValue()
                : SerialSourceType.SUPPLIER.getValue());
        serial.setState(state);
        return serial;
    }

}
