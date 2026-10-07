package com.xdp.inv.model;

import com.xdp.erp.accounting.share.dto.XDPBasePersistModel;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;


@Entity
@Table(name = "system_sequence")
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class SystemSequence extends XDPBasePersistModel<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long cid;

    @Column(nullable = false, length = 50)
    private String code;

    @Column(nullable = false)
    private Long currentValue;
}
