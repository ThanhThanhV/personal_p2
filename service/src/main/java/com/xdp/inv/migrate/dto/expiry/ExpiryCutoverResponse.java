package com.xdp.inv.migrate.dto.expiry;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Value;

import java.util.List;
import java.util.Map;

@Value
@Builder
@Schema(description = "Kết quả một batch; completed chỉ nói hết phạm vi quét, không thay cho kiểm tra lại toàn company")
public class ExpiryCutoverResponse {

    @Schema(description = "Company lấy từ cid")
    long companyId;

    @Schema(description = "True: chỉ kiểm tra, không ghi")
    boolean check;

    @Schema(description = "False nếu schema thiếu/sai: không quét dữ liệu, không chụp mốc throughId mới")
    boolean schemaReady;

    @Schema(description = "Lỗi schema cần xử lý bằng API /schema hoặc DDL riêng trước khi backfill")
    List<ExpiryCutoverSchemaIssue> schemaIssues;

    @Schema(description = "Có lỗi schema hoặc dòng dữ liệu: batch không ghi và không tiến cursor ghi")
    boolean blocked;

    @Schema(description = "Đã đọc hết cả hai phạm vi ID trong lượt quét; vẫn phải xử lý các blockedRows")
    boolean completed;

    @Schema(description = "Mốc Item cần giữ nguyên cho batch tiếp")
    long itemThroughId;

    @Schema(description = "Mốc transaction cần giữ nguyên cho batch tiếp")
    long transactionThroughId;

    @Schema(description = "Cursor Item cho request tiếp; batch ghi bị chặn trả cursor đầu vào")
    long nextItemAfterId;

    @Schema(description = "Cursor transaction cho request tiếp; batch ghi bị chặn trả cursor đầu vào")
    long nextTransactionAfterId;

    @Schema(description = "Số Item đọc trong batch")
    int scannedItems;

    @Schema(description = "Số transaction quét, gồm cả những loại/trạng thái được bỏ qua")
    int scannedTransactions;

    @Schema(description = "Số dòng lỗi chặn ghi toàn batch")
    int blockedRows;

    @Schema(description = "Tổng số cảnh báo không chặn, ví dụ mất header")
    int warningRows;

    @Schema(description = "Số Item thực sự cập nhật; check=true luôn 0")
    int updatedItems;

    @Schema(description = "Số history hiện tại thực sự thêm; check=true luôn 0")
    int insertedHistories;

    @Schema(description = "Số snapshot PENDING thực sự cập nhật; check=true luôn 0")
    int updatedSnapshots;

    @Schema(description = "Số dòng theo ITEM:action hoặc GR:action; tính cả phần vượt issueLimit")
    Map<String, Integer> actions;

    @Schema(description = "ID lỗi/cảnh báo trong giới hạn issueLimit")
    List<ExpiryCutoverIssue> issues;

    @Schema(description = "True khi danh sách issues đã bị giới hạn")
    boolean issuesTruncated;

    @Schema(description = "Hướng dẫn xử lý/tiếp tục")
    String continuation;
}
