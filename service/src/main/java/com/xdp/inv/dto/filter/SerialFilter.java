package com.xdp.inv.dto.filter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "SerialFilter", description = "Bộ lọc tra cứu serial; trường null hoặc rỗng được hiểu là không lọc")
public class SerialFilter {

    @Schema(description = "Từ khóa tìm gần đúng theo mã serial, mã serial nhà cung cấp hoặc mã vật tư; API theo chứng từ tìm thêm mã chứng từ", example = "SN-2026-0001")
    String keyword;

    @Schema(description = "Trạng thái master serial", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"}, example = "ACTIVE")
    String state;

    @Schema(description = "Nguồn tạo serial", allowableValues = {"system", "supplier"}, example = "supplier")
    String sourceType;

    @Schema(description = "Danh sách ID vật tư/hàng hóa", example = "[101,102]")
    List<Long> itemIds;

    @Schema(description = "Danh sách ID serial cần lấy; dùng khi xuất các dòng được chọn", example = "[677134909626881,677134909626882]")
    List<Long> serialIds;

    @Schema(description = "Danh sách ID lô hiện tại hoặc lô phát sinh giao dịch", example = "[201,202]")
    List<Long> lotIds;

    @Schema(description = "Danh sách ID site hiện tại hoặc site phát sinh giao dịch", example = "[301]")
    List<Long> siteIds;

    @Schema(description = "Danh sách ID kho hiện tại hoặc kho phát sinh giao dịch", example = "[401]")
    List<Long> warehouseIds;

    @Schema(description = "Danh sách ID vị trí kho hiện tại hoặc vị trí phát sinh giao dịch", example = "[501]")
    List<Long> locationIds;

    @Schema(description = "Chỉ lấy serial đang còn tồn kho; để trống để lấy tất cả", example = "true")
    Boolean inStock;

    @Schema(description = "Chỉ lấy serial đang được chứng từ nháp giữ; để trống để lấy tất cả", example = "false")
    Boolean reserved;

    @Schema(description = "Nhóm giao dịch kho; áp dụng cho tra cứu theo chứng từ", allowableValues = {"GR", "GI", "TRANSFER", "ADJ-IN", "ADJ-OUT"}, example = "GI")
    String transaction;

    @Schema(description = "Loại nghiệp vụ chi tiết; áp dụng cho tra cứu theo chứng từ", example = "GI-RET")
    String transType;

    @Schema(description = "Trạng thái lịch sử serial; áp dụng cho tra cứu theo chứng từ", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"}, example = "ACTIVE")
    String historyState;

    @Schema(description = "Trạng thái đầu phiếu kho; áp dụng cho tra cứu theo chứng từ", example = "1")
    Integer headerStatus;

    @Schema(description = "Thời điểm giao dịch từ; áp dụng cho tra cứu theo chứng từ", example = "2026-09-01T00:00:00Z")
    Instant fromDate;

    @Schema(description = "Thời điểm giao dịch đến; áp dụng cho tra cứu theo chứng từ", example = "2026-09-30T23:59:59Z")
    Instant toDate;

    @Schema(description = "ID đầu phiếu kho; dùng chủ yếu cho API tra cứu theo chứng từ", example = "677134909626880")
    Long headerId;

    @Schema(description = "Danh sách ID dòng giao dịch kho cần lọc", example = "[677134909626881,677134909626882]")
    List<Long> transactionIds;

    public String getKeyword() {
        return normalizedUpperOrNull(keyword);
    }

    public Long getHeaderId() {
        return headerId;
    }

    public List<Long> getTransactionIds() {
        return valuesOrEmpty(transactionIds);
    }

    public String getState() {
        return normalizedUpperOrNull(state);
    }

    public String getSourceType() {
        String normalized = trimOrNull(sourceType);
        return normalized != null ? normalized.toLowerCase(Locale.ROOT) : null;
    }

    public List<Long> getItemIds() {
        return valuesOrEmpty(itemIds);
    }

    public List<Long> getSerialIds() {
        return valuesOrEmpty(serialIds);
    }

    public List<Long> getLotIds() {
        return valuesOrEmpty(lotIds);
    }

    public List<Long> getSiteIds() {
        return valuesOrEmpty(siteIds);
    }

    public List<Long> getWarehouseIds() {
        return valuesOrEmpty(warehouseIds);
    }

    public List<Long> getLocationIds() {
        return valuesOrEmpty(locationIds);
    }

    public String getTransaction() {
        return normalizedUpperOrNull(transaction);
    }

    public String getTransType() {
        return normalizedUpperOrNull(transType);
    }

    public String getHistoryState() {
        return normalizedUpperOrNull(historyState);
    }

    private List<Long> valuesOrEmpty(List<Long> values) {
        return values != null ? values : List.of();
    }

    private String normalizedUpperOrNull(String value) {
        String normalized = trimOrNull(value);
        return normalized != null ? normalized.toUpperCase(Locale.ROOT) : null;
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }


}
