package com.xdp.inv.model;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.models.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_accounting_idx", columnList = "companyId, itemTransactionId"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvAccounting extends BaseEntity<Long> {
    @Id
    private Long id;
    private Long companyId;
    private Long itemTransactionId;
    private String accounting;
    //debit, credit
    private String type;
    private Double amount;

}
