package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Document;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Line;
import com.xdp.lib.dto.RequestContext;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.Comparator;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.JSON;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;

/**
 * Giá replay lấy từ snapshot đã lưu tại Kho, kể cả nguồn PO/MRP có giá 0.
 * Theo quyết định nghiệp vụ 30/10: không bắt PO/MRP đổi giá trước, không sửa ngược hoặc gọi resync nguồn.
 * Sửa trực tiếp tại Kho phải hiện rõ việc đối soát nguồn còn chờ trong response/audit của cùng revision.
 */
@Service
class RevalueSourcePolicy {

    ObjectNode describe(RequestContext context, InventoryRevalueRequest request, RevalueRows snapshot) {
        ObjectNode proof = JSON.createObjectNode().put("companyId", context.getCompanyId());
        proof.putArray("externalSources");
        for (Document document : request.getDocuments().stream().sorted(Comparator.comparing(Document::getCode)).toList()) {
            for (Line selected : document.getItems().stream().sorted(Comparator.comparing(Line::getTransactionId)).toList()) {
                ObjectNode line = snapshot.get("inv_transaction", selected.getTransactionId());
                ObjectNode header = snapshot.get("inv_header", number(line, "inv_header_id"));
                String application = text(header, "application");
                String type = text(header, "trans_type");
                String source = "";
                if ("scm-po-service".equalsIgnoreCase(application)
                        || "GR-PO".equalsIgnoreCase(type) || "GR-PO".equalsIgnoreCase(text(header, "transaction"))) {
                    source = "PO";
                } else if (Set.of("mrp-service", "scm-mrp-service").contains(application)
                        || "GR-PROD".equalsIgnoreCase(type) || "GR-PROD".equalsIgnoreCase(text(header, "transaction"))) {
                    source = "MRP";
                }
                if (source.isEmpty()) {
                    continue;
                }
                boolean corrected = "CORRECT_SOURCE_COST".equals(document.getAction());
                proof.withArray("externalSources").addObject().put("code", document.getCode())
                        .put("transactionId", selected.getTransactionId()).put("source", source)
                        .put("status", corrected ? "PENDING_SOURCE_RECONCILIATION" : "INVENTORY_SNAPSHOT_USED")
                        .put("message", corrected
                                ? "Đã lập kế hoạch sửa giá tại Kho; không cập nhật ngược " + source
                                        + ". Cần đối soát nguồn trước lần đồng bộ giá tiếp theo."
                                : "Replay theo giá hiện có ở Kho, chấp nhận giá 0. Nếu " + source
                                        + " có giá mới, cập nhật giá vào Kho rồi chạy lại check/apply.");
            }
        }
        return proof;
    }
}
