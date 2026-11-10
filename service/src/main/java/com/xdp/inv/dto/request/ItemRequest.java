package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.xdp.inv.config.json.deserializer.ExpiryCalculationMethodDeserializer;
import com.xdp.inv.config.json.deserializer.StrictBooleanDeserializer;
import com.xdp.inv.config.json.deserializer.StrictIntegerDeserializer;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Deprecated(forRemoval = true)
public class ItemRequest implements Serializable {

    @Schema(description = "Ids")
    Set<Long> ids;

    @Schema(description = "Codes")
    Set<String> codes;

    @Schema(description = "ID đầu phiếu")
    Long headerId;

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Tên đối tượng")
    String name;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "ID goods loại")
    Long goodsTypeId;

    @Schema(description = "ID goods origin")
    Long goodsOriginId;

    @Schema(description = "ID goods nhóm")
    Long goodsGroupId;

    @Schema(description = "Goods nhóm mã")
    String goodsGroupCode;

    @Schema(description = "ID goods property")
    Long goodsPropertyId;

    @Schema(description = "Phương pháp tính giá vốn. Không bắt buộc cho loại dịch vụ/tài sản; các loại khác bắt buộc. "
            + "Khi cập nhật, bỏ field để giữ phương pháp hiện tại. "
            + "Chặn thay đổi nếu Item có giao dịch kho với trạng thái đầu phiếu 1, 2 hoặc 5; không kiểm tra PO khi chỉ đổi phương pháp.",
            example = "FIFO", allowableValues = {"NO_COST", "STANDARD_COST", "LOT", "MOVING_AVERAGE",
            "MANUAL_SPECIFIC_COST", "AVERAGE_PERIOD", "FIFO", "LIFO", "FEFO"})
    String pricingMethod;

    @Builder.Default
    @Schema(description = "Cờ quản lý lô hiện hữu dùng cho điều chuyển; độc lập với useManualLot")
    Boolean lotManaged = false;

    @Builder.Default
    @Schema(description = "Bật để bắt buộc chọn mã lô trong danh mục khi nhập kho; "
            + "tắt để hệ thống tự sinh mã lô như hiện tại. Có thể thay đổi tự do và không ảnh hưởng dữ liệu đã duyệt.",
            defaultValue = "false")
    Boolean useManualLot = false;

    @Schema(description = "Vật tư/hàng hóa loại")
    String itemType;

    // Hang hoa luu kho (Mac dinh la False)
    @Builder.Default
    @Schema(description = "Stock")
    Boolean stock = false;

    // So ngay mua toi thieu cua Hang hoa
    @Schema(description = "Lead time")
    Integer leadTime;

    // Ton kho an toan
    @Schema(description = "Safety stock")
    Long safetyStock;

    @Schema(description = "Đơn vị tính gốc của Item, không phải đơn vị nhập trên chứng từ. "
            + "Chỉ được đổi khi không có usage kho/PO theo policy. Khi đổi phải gửi exchanges là bộ quy đổi thay thế đầy đủ; "
            + "thiếu/null exchanges bị từ chối. Mã đơn vị được chuẩn hóa và phải tồn tại trong company.", example = "BOX")
    String unit;
    @Schema(description = "Sku")
    String sku;

    @Schema(description = "Quản lý HSD; chỉ nhận JSON boolean true/false, không nhận 0/1 hoặc chuỗi. "
            + "Mặc định tắt khi tạo mới. Bỏ cả bộ expiryManaged/method/days khi cập nhật để "
            + "giữ cấu hình hiện tại.", type = "boolean", defaultValue = "false", example = "true")
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    Boolean expiryManaged;

    @Schema(description = "Bắt buộc khi bật quản lý HSD: MANUFACTURE_DATE theo NSX; TRANSACTION_DATE theo ngày giao "
            + "dịch của phiếu; MANUAL nhập trực tiếp HSD. Gửi mã chuỗi, không nhận số thứ tự 0/1/2.",
            example = ExpiryCalculationMethod.TRANSACTION_DATE, allowableValues = {
                    ExpiryCalculationMethod.MANUFACTURE_DATE, ExpiryCalculationMethod.TRANSACTION_DATE,
                    ExpiryCalculationMethod.MANUAL}, nullable = true)
    @JsonDeserialize(using = ExpiryCalculationMethodDeserializer.class)
    String expiryCalculationMethod;

    @Schema(description = "Số ngày HSD nguyên dương, bắt buộc với hai công thức. MANUAL hoặc tắt quản lý chuẩn hóa về "
            + "null.", minimum = "1", type = "integer", example = "30", nullable = true)
    @JsonDeserialize(using = StrictIntegerDeserializer.class)
    Integer expiryDays;

    @Schema(description = "Số ngày tồn kho; độc lập với expiryDays")
    Integer shelfLife;

    @Schema(description = "Min on hand")
    Integer minOnHand;

    @Schema(description = "Max on hand")
    Integer maxOnHand;

    // Tai khoan ke toan
    @Schema(description = "ID tài khoản")
    String accountId;

    // Tai khoan doanh thu
    @Schema(description = "Revenue tài khoản")
    String revenueAccount;

    // Tai khoan ke toan
    @Schema(description = "Cogs tài khoản")
    String cogsAccount;

    @Schema(description = "Giá tiêu chuẩn")
    BigDecimal standardCost;

    // Trong luong vat tu
    @Schema(description = "Gross weight")
    Double grossWeight;

    // Don vi tinh cua trong luong
    @Schema(description = "Weight unit")
    String weightUnit;

    // Quy cach dong kien
    @Schema(description = "Size")
    String size;

    // Khoi luong tinh (kg)
    @Schema(description = "Net weight (kg)")
    Double netWeight;

    // Ma vat tu thay the
    @Schema(description = "Old material number")
    String oldMaterialNumber;

    @Schema(name = "vendorId", description = "ID nha cung cap")
    Long vendorId;

    @Schema(name = "vendorItemCode", description = "Mã hàng NCC quản lý")
    String vendorItemCode;


    @Schema(name = "itemNameXML", description = "Tên hàng hoá theo XML (không bắt buộc, không đồng bộ MDM)", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    String itemNameXML;

    @Schema(name = "orgId", description = "ID to chuc")
    Long orgId;

    @Builder.Default
    @Schema(description = "Bật quản lý từng đơn vị hàng hóa bằng serial. "
            + "Khi false, serialSupplierRequired bắt buộc phải false.", defaultValue = "false")
    Boolean serialRequired = false;

    @Builder.Default
    @JsonAlias("supplierSerialRequired")
    @Schema(description = "Bắt buộc nhập serial vật lý của nhà cung cấp/người dùng. "
            + "Chỉ được bật khi serialRequired=true; false nghĩa là hệ thống tự sinh serial vật lý.",
            defaultValue = "false")
    Boolean serialSupplierRequired = false;

    List<ItemAttributeRequest> attributes;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = ApplicationConstants.ENTITY_ACTIVE;

    @Schema(description = "Bộ quy đổi đầy đủ mới nhất khi tạo/cập nhật Item, kể cả khi không đổi đơn vị gốc. "
            + "Khi tạo Item mới (kể cả sao chép), itemId/itemCode trong từng quy đổi được gán theo Item mới; không cập nhật quy đổi của hàng nguồn. "
            + "Khi tạo/import, wholeQuantityOnly của các quy đổi nhận theo serialRequired: "
            + "serial=true thì true, còn lại false. "
            + "Identity khóa, rate=1 của đơn vị khác gốc chỉ được bỏ khi không tham gia cạnh quy đổi nào; các cạnh thực tế vẫn phải nối về gốc. "
            + "Đối chiếu DB theo cặp fromUnit/toUnit: giữ ID và cập nhật cạnh khớp, tạo cạnh mới, xóa khỏi bảng cấu hình cạnh bị bỏ; không cần cờ xóa. "
            + "[] chỉ giữ identity unit→unit=1, active và locked; null khi không đổi unit giữ quy đổi hiện tại. "
            + "Khi đổi gốc, hệ thống dựng lại quy đổi từ bộ gửi lên. Item/quy đổi/lịch sử tạo, sửa, xóa cùng transaction. "
            + "Đồ thị phải nối tới gốc mới, tỷ lệ dương và lưu chính xác NUMERIC(38,12). Item serial chỉ cho phép số lượng nguyên.",
            example = "[{\"fromUnit\":\"CASE\",\"toUnit\":\"BOX\",\"rate\":10,\"wholeQuantityOnly\":false,\"lock\":false}]")
    List<ItemExchangeRequest> exchanges;

    @Schema(description = "Hình thức hàng hoá (code Category type=form)")
    String tagType;

    @Schema(description = "Tags nội bộ/khách hàng (list code Category type=form)")
    List<String> tags;

    public String getCode() {
        if (this.code != null) {
            return this.code.toUpperCase();
        }
        return null;
    }

}
