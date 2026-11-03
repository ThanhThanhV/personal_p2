package com.xdp.inv.handler.import_data.dto;

import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "ImportErrors", description = "Danh sách lỗi import được nhóm theo đối tượng nguồn")
public class ImportErrors {

    @Schema(description = "Map khóa ID/checkId đầu phiếu nguồn -> danh sách lỗi đầu phiếu; không dùng ID DB mới sinh.")
    Map<Long, List<InfoMessageDTO>> headers = new LinkedHashMap<>();

    @Schema(description = "Map checkId dòng nguồn -> danh sách lỗi. Trùng hàng/site/kho/vị trí có field=item; "
            + "dòng đầu đã chiếm khóa, dòng lặp sau nhận thông báo để sửa.",
            example = "{\"11\":[{\"field\":\"item\",\"message\":\"Hàng hóa bị trùng tại kho/vị trí đã chọn\"}]}")
    Map<Long, List<InfoMessageDTO>> transactions = new LinkedHashMap<>();

    @Schema(description = "Map số thứ tự/checkId dòng dữ liệu hoặc serial nguồn -> danh sách lỗi theo API import.")
    Map<Long, List<InfoMessageDTO>> rows = new LinkedHashMap<>();

    public boolean hasError() {
        return ObjectUtils.isNotEmpty(headers)
                || ObjectUtils.isNotEmpty(transactions)
                || ObjectUtils.isNotEmpty(rows);
    }

    public void addHeader(Long headerId, String field, ApplicationConstants.ValidationCode code) {
        headers
                .computeIfAbsent(headerId, k -> new ArrayList<>())
                .add(buildMessage(field, code));
    }

    public void addTransaction(Long transactionId, String field, ApplicationConstants.ValidationCode code) {
        transactions
                .computeIfAbsent(transactionId, k -> new ArrayList<>())
                .add(buildMessage(field, code));
    }

    public void addTransaction(Long transactionId, String field, ApplicationConstants.ValidationCode code, Object... args) {
        transactions
                .computeIfAbsent(transactionId, k -> new ArrayList<>())
                .add(buildMessage(field, code, args));
    }

    /** Them message da duoc resolve san vao loi cua dong transaction. */
    public void addTransactionText(Long transactionId, String field, String message) {
        transactions
                .computeIfAbsent(transactionId, k -> new ArrayList<>())
                .add(InfoMessageDTO.builder().field(field).message(message).build());
    }

    /** Them loi da resolve vao cap header de FE hien thi va van giu rollback import. */
    public void addHeaderText(Long headerId, String field, String message) {
        if (headerId == null || ObjectUtils.isEmpty(message)) {
            return;
        }
        headers.computeIfAbsent(headerId, key -> new ArrayList<>())
                .add(InfoMessageDTO.builder().field(field).message(message).build());
    }

    /** Gop loi serial vao ket qua import chung theo dung cap header/dong/serial. */
    public void merge(ImportErrors other) {
        if (other == null) {
            return;
        }
        other.headers.forEach((key, value) -> headers
                .computeIfAbsent(key, ignored -> new ArrayList<>()).addAll(value));
        other.transactions.forEach((key, value) -> transactions
                .computeIfAbsent(key, ignored -> new ArrayList<>()).addAll(value));
        other.rows.forEach((key, value) -> rows
                .computeIfAbsent(key, ignored -> new ArrayList<>()).addAll(value));
    }

    private InfoMessageDTO buildMessage(String field, ApplicationConstants.ValidationCode code) {
        return InfoMessageDTO.builder()
                .field(field)
                .message(MessageContext.getMessage(code.getMsg()))
                .build();
    }

    private InfoMessageDTO buildMessage(String field, ApplicationConstants.ValidationCode code, Object... args) {
        return InfoMessageDTO.builder()
                .field(field)
                .message(MessageContext.getMessage(code.getMsg(), args))
                .build();
    }

    public void addTransactionErrors(Map<Long, List<InfoMessageDTO>> infoMessages) {
        if (ObjectUtils.isEmpty(infoMessages)) {
            return;
        }

        infoMessages.forEach((transactionId, messages) -> {
            if (ObjectUtils.isEmpty(messages)) {
                return;
            }

            transactions
                    .computeIfAbsent(transactionId, k -> new ArrayList<>())
                    .addAll(messages);
        });
    }

    /** Thêm một lỗi master-data theo correlation ID và mã message đa ngôn ngữ. */
    public void addRow(Long rowId, String field, ApplicationConstants.ValidationCode code, Object... args) {
        if (rowId == null) {
            return;
        }
        rows.computeIfAbsent(rowId, key -> new ArrayList<>())
                .add(buildMessage(field, code, args));
    }

    /** Gộp danh sách InfoMessageDTO của một dòng vào kết quả import chung. */
    public void addRowMessages(Long rowId, List<InfoMessageDTO> messages) {
        if (rowId == null || ObjectUtils.isEmpty(messages)) {
            return;
        }
        rows.computeIfAbsent(rowId, key -> new ArrayList<>()).addAll(messages);
    }

}
