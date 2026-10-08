package com.xdp.inv.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CfgQrTemplateDTO {

    Long id;
    Long companyId;

    @Schema(description = "Mã cấu hình")
    String templateCode;

    @Schema(description = "Tên cấu hình mẫu")
    String templateName;

    @Schema(description = "Loại nghiệp vụ: ITEM, INV_GR, INV_GI")
    String businessType;

    @Schema(description = "Kiểu dữ liệu nghiệp vụ: ITEM, INV_GR, INV_GI")
    String dataType;

    @Schema(description = "Ký tự phân cách: |, ;, ,, -, TAB")
    String separatorChar;

    @Schema(description = "Danh sách trường thông tin bật/tắt và thứ tự sắp xếp")
    List<Map<String, Object>> fieldsConfig;

    @Schema(description = "Khổ giấy in: A4, A5, ROLL, OTHER")
    String paperSize;

    BigDecimal paperWidth;
    BigDecimal paperHeight;

    @Schema(description = "Chiều rộng tem (mm)")
    BigDecimal labelWidth;

    @Schema(description = "Chiều cao tem (mm)")
    BigDecimal labelHeight;

    @Schema(description = "Khoảng cách giữa các tem (mm)")
    BigDecimal labelGap;

    @Schema(description = "Chế độ số lượng in: FIXED, BY_QUANTITY")
    String printQtyMode;

    @Schema(description = "Số bản in mặc định")
    Integer defaultCopies;

    String description;
    Boolean isDefault;
    Integer status;

    @Schema(description = "Trường thông tin trên mã QR")
    String zone1Field;

    @Schema(description = "Chữ tùy chỉnh trên mã QR")
    String zone1CustomText;

    @Schema(description = "Trường thông tin dưới mã QR")
    String zone3Field;

    @Schema(description = "Kích thước mã QR (mm)")
    BigDecimal qrSize;

    @Schema(description = "Vị trí mã QR: LEFT, RIGHT")
    String qrPosition;

    @Schema(description = "Miêu tả in lên tem")
    String customDescription;

    @Schema(description = "Danh sách trường chữ in trên tem")
    List<Map<String, Object>> displayTextFields;

    Instant createDate;
    String createBy;
    Instant modifiedDate;
    String updateBy;
}
