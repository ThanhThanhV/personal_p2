package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "cfg_qr_template", indexes = {
        @Index(name = "idx_cfg_qr_tmpl_company_type", columnList = "companyId, businessType"),
        @Index(name = "idx_cfg_qr_tmpl_code", columnList = "companyId, templateCode"),
        @Index(name = "idx_cfg_qr_tmpl_status", columnList = "companyId, status")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CfgQrTemplate extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    Long id;

    @Column(name = "template_code", nullable = false, length = 50)
    String templateCode;

    @Column(name = "template_name", nullable = false, length = 255)
    String templateName;

    @Column(name = "business_type", nullable = false, length = 50)
    String businessType;

    @Column(name = "data_type", nullable = false, length = 20)
    String dataType;

    @Column(name = "separator_char", nullable = false, length = 10)
    String separatorChar;

    @Type(JsonType.class)
    @Column(name = "fields_config", columnDefinition = "jsonb", nullable = false)
    List<Map<String, Object>> fieldsConfig;

    @Column(name = "paper_size", length = 20)
    String paperSize;

    @Column(name = "paper_width")
    BigDecimal paperWidth;

    @Column(name = "paper_height")
    BigDecimal paperHeight;

    @Column(name = "label_width")
    BigDecimal labelWidth;

    @Column(name = "label_height")
    BigDecimal labelHeight;

    @Column(name = "label_gap")
    BigDecimal labelGap;

    @Column(name = "print_qty_mode", length = 20)
    String printQtyMode;

    @Column(name = "default_copies")
    Integer defaultCopies;

    @Column(columnDefinition = "TEXT")
    String description;

    @Column(name = "is_default")
    Boolean isDefault;

    @Column(name = "zone1_field", length = 50)
    String zone1Field;

    @Column(name = "zone1_custom_text", length = 255)
    String zone1CustomText;

    @Column(name = "zone3_field", length = 50)
    String zone3Field;

    @Column(name = "qr_size")
    BigDecimal qrSize;

    @Column(name = "qr_position", length = 20)
    String qrPosition;

    @Column(name = "custom_description", columnDefinition = "TEXT")
    String customDescription;

    @Type(JsonType.class)
    @Column(name = "display_text_fields", columnDefinition = "jsonb")
    List<Map<String, Object>> displayTextFields;
}
