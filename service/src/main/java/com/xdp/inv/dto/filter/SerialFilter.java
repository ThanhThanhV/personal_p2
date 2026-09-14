package com.xdp.inv.dto.filter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.LinkedHashSet;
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

    @Schema(description = "Trạng thái master serial; trường đơn tương thích UI cũ", allowableValues = {"DRAFT", "ACTIVE", "REPLACED", "CANCELLED"}, example = "ACTIVE")
    String state;

    @Schema(description = "Danh sách trạng thái master serial; dùng cho bộ lọc chọn nhiều", example = "[\"DRAFT\",\"ACTIVE\"]")
    List<String> states;

    @Schema(
            description = "Danh sách trạng thái vòng đời hiển thị; dùng cho bộ lọc chọn nhiều trên màn quản lý serial",
            allowableValues = {"PRE_REGISTERED", "PENDING_RECEIPT", "IN_STOCK", "RESERVED", "OUT_OF_STOCK", "REPLACED", "CANCELLED", "INCONSISTENT"},
            example = "[\"IN_STOCK\",\"RESERVED\"]")
    List<String> lifecycleStatuses;

    @Schema(description = "Nguồn tạo serial; trường đơn tương thích UI cũ", allowableValues = {"system", "supplier"}, example = "supplier")
    String sourceType;

    @Schema(description = "Danh sách nguồn tạo serial; dùng cho bộ lọc chọn nhiều", example = "[\"system\",\"supplier\"]")
    List<String> sourceTypes;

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

    @Schema(description = "Nhóm giao dịch kho; trường đơn tương thích UI cũ", allowableValues = {"GR", "GI", "TRANSFER", "ADJ-IN", "ADJ-OUT"}, example = "GI")
    String transaction;

    @Schema(description = "Danh sách nhóm giao dịch kho; dùng cho bộ lọc chọn nhiều theo chứng từ", example = "[\"GR\",\"GI\"]")
    List<String> transactions;

    @Schema(description = "Loại nghiệp vụ chi tiết; trường đơn tương thích UI cũ", example = "GI-RET")
    String transType;

    @Schema(description = "Danh sách loại nghiệp vụ chi tiết; dùng cho bộ lọc chọn nhiều theo chứng từ", example = "[\"GR-PO\",\"GI-RET\"]")
    List<String> transTypes;

    @Schema(description = "Trạng thái lịch sử serial; trường đơn tương thích UI cũ", allowableValues = {"DRAFT", "ACTIVE", "CANCELLED"}, example = "ACTIVE")
    String historyState;

    @Schema(description = "Danh sách trạng thái lịch sử serial; dùng cho bộ lọc chọn nhiều theo chứng từ", example = "[\"DRAFT\",\"ACTIVE\"]")
    List<String> historyStates;

    @Schema(description = "Trạng thái đầu phiếu kho; trường đơn tương thích UI cũ", example = "1")
    Integer headerStatus;

    @Schema(description = "Danh sách trạng thái đầu phiếu kho; dùng cho bộ lọc chọn nhiều theo chứng từ", example = "[0,1]")
    List<Integer> headerStatuses;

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

    public List<String> getStates() {
        return mergeNormalized(state, states, true);
    }

    public List<String> getLifecycleStatuses() {
        return normalizeValues(lifecycleStatuses, true);
    }

    public String getSourceType() {
        String normalized = trimOrNull(sourceType);
        return normalized != null ? normalized.toLowerCase(Locale.ROOT) : null;
    }

    public List<String> getSourceTypes() {
        return mergeNormalized(sourceType, sourceTypes, false);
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

    public List<String> getTransactions() {
        return mergeNormalized(transaction, transactions, true);
    }

    public String getTransType() {
        return normalizedUpperOrNull(transType);
    }

    public List<String> getTransTypes() {
        return mergeNormalized(transType, transTypes, true);
    }

    public String getHistoryState() {
        return normalizedUpperOrNull(historyState);
    }

    public List<String> getHistoryStates() {
        return mergeNormalized(historyState, historyStates, true);
    }

    public List<Integer> getHeaderStatuses() {
        LinkedHashSet<Integer> normalized = new LinkedHashSet<>();
        if (headerStatus != null) {
            normalized.add(headerStatus);
        }
        if (headerStatuses != null) {
            headerStatuses.stream().filter(java.util.Objects::nonNull).forEach(normalized::add);
        }
        return List.copyOf(normalized);
    }

    private List<Long> valuesOrEmpty(List<Long> values) {
        return values != null ? values : List.of();
    }

    private List<String> mergeNormalized(String scalar, List<String> values, boolean uppercase) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        String normalizedScalar = normalizeValue(scalar, uppercase);
        if (normalizedScalar != null) {
            normalized.add(normalizedScalar);
        }
        normalizeValues(values, uppercase).forEach(normalized::add);
        return List.copyOf(normalized);
    }

    private List<String> normalizeValues(List<String> values, boolean uppercase) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        values.stream().map(value -> normalizeValue(value, uppercase))
                .filter(java.util.Objects::nonNull).forEach(normalized::add);
        return List.copyOf(normalized);
    }

    private String normalizeValue(String value, boolean uppercase) {
        String normalized = trimOrNull(value);
        if (normalized == null) {
            return null;
        }
        return uppercase
                ? normalized.toUpperCase(Locale.ROOT)
                : normalized.toLowerCase(Locale.ROOT);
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
