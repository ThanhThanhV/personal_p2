package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

/**
 * Master dinh danh duy nhat cua serial trong mot company.
 * Bang nay tra loi: "Serial nay la gi, thuoc item nao va duoc tao tu nguon nao?".
 *
 * <p>Master khong dai dien vi tri ton. Vi tri hien tai nam trong
 * {@code serial_inventory}; reservation va lich su nam trong
 * {@code serial_transaction}.</p>
 *
 * <p>Supplier co the duoc import truoc o DRAFT ma chua co source transaction.
 * System duoc tao va cap ma ngay khi tao GR/ADJ-IN DRAFT. Sau approve, master
 * chuyen ACTIVE va tiep tuc ton tai ke ca khi serial da xuat het kho.</p>
 */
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

    /** Ma noi bo do MD GenCode refId {@code serial} cap; moi master moi bat buoc co gia tri. */
    @Column(name = "serial_code", nullable = false)
    private String serialCode;

    /** Ma vat ly nha cung cap/nguoi dung nhap; null voi serial system. */
    @Column(name = "supplier_serial_code")
    private String supplierSerialCode;

    @Column(name = "source_type")
    private String sourceType;

    /** Transaction tang ton dau tien da claim/tao serial; null khi supplier moi import. */
    @Column(name = "source_transaction_id")
    private Long sourceTransactionId;

    @Column(name = "source_transaction_code")
    private String sourceTransactionCode;

    /** DRAFT khi chua nhap kho, ACTIVE trong vong doi su dung, CANCELLED khi dao GR. */
    @Column(name = "state")
    private String state;

    /** Chan moi duong ghi JPA/JDBC tao master khong co ma noi bo. */
    @PrePersist
    @PreUpdate
    public void validateIdentity() {
        if (serialCode == null || serialCode.isBlank()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_receipt_system_code_required,
                    itemCode != null ? itemCode : itemId);
        }
    }

    /** Tao master system da gan ngay vao mot transaction tang ton. */
    public static Serial of(RequestContext context,
                               InvTransaction transaction,
                               ItemDTO item,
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
        serial.setSourceType(com.xdp.inv.serial.support.SerialItemPolicy.usesSupplierSerial(item)
                ? SerialSourceType.SUPPLIER.getValue()
                : SerialSourceType.SYSTEM.getValue());
        serial.setState(state);
        return serial;
    }

    /**
     * Tao master supplier doc lap, chua thuoc mot chung tu kho nao.
     * Trang thai vong doi tong hop luc nay la PRE_REGISTERED.
     */
    public static Serial supplier(
            RequestContext context,
            ItemDTO item,
            String serialCode,
            String supplierSerialCode
    ) {
        Serial serial = new Serial();
        serial.setId(SnowflakeId.getInstance().nextId());
        serial.setCompanyId(context.getCompanyId());
        serial.setItemId(item.getId());
        serial.setItemCode(item.getCode());
        serial.setSerialCode(serialCode);
        serial.setSupplierSerialCode(supplierSerialCode);
        serial.setSourceType(SerialSourceType.SUPPLIER.getValue());
        serial.setState(com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState.DRAFT.getValue());
        return serial;
    }

    /** Tao master ACTIVE cho thiet bi thay the, khong lam thay doi item ton kho. */
    public static Serial replacement(
            RequestContext context,
            Serial source,
            String serialCode,
            String supplierSerialCode
    ) {
        return Serial.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .itemId(source.getItemId())
                .itemCode(source.getItemCode())
                .serialCode(serialCode)
                .supplierSerialCode(supplierSerialCode)
                .sourceType(supplierSerialCode == null
                        ? SerialSourceType.SYSTEM.getValue()
                        : SerialSourceType.SUPPLIER.getValue())
                .state(com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState.ACTIVE.getValue())
                .build();
    }

}
