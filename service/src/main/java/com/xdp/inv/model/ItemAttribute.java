package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.converter.HashMapConverter;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.util.Date;
import java.util.Map;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "attr_item", columnList = "companyId, itemId"),
        @Index(name = "attr_code", columnList = "companyId, code"),
        @Index(name = "attr_name", columnList = "companyId, name"),
        @Index(name = "attr_type", columnList = "companyId, type"),
        @Index(name = "attr_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemAttribute extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private Long itemId;
    private String code;
    private String name;
    private String type;
    private Double numberValue;
    private Date dateValue;
    private String stringValue;
    @Convert(converter = HashMapConverter.class)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> locale;

}
