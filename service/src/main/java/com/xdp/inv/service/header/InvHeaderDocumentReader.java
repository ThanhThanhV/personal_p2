package com.xdp.inv.service.header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.stream.Stream;

/**
 * Cổng đọc chứng từ dùng chung cho workflow và execution, luôn giữ company scope từ RequestContext.
 * <p><b>Entity/DTO:</b> findById đọc entity rồi detach qua writer trước khi caller sửa trạng thái;
 * nhờ vậy query tiếp theo không làm JPA tự flush đầu phiếu giữa luồng. getById đọc DTO và bổ sung
 * cấu hình workflow để validator/handler nhận đúng dữ liệu dùng chọn nhánh.</p>
 * <p><b>Chi tiết:</b> các hàm đọc dòng hàng, dòng lô và task mở/join transaction qua TransactionTemplate,
 * materialize đúng dữ liệu phiếu rồi đóng stream trước khi trả List. List được giữ khi caller cần
 * lập nhiều nhóm khóa hoặc chạy nhiều bước validation trên cùng tập dòng.</p>
 * <p>Đây là nơi đọc, không chốt trạng thái/tổng tiền. Snapshot trước khóa không thay thế lần đọc
 * kiểm tra sau khóa; không dùng reader để cache chứng từ qua các command.</p>
 */
@Service
@RequiredArgsConstructor
public class InvHeaderDocumentReader {

    private final InvHeaderRepo repo;
    private final InvHeaderWriter headerWriter;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final WmsTaskLineRepo wmsTaskLineRepo;
    private final TransactionTemplate transactionTemplate;
    private final EntityManager entityManager;

    /**
     * Đọc theo company/id rồi detach header; caller có thể sửa trong RAM và chủ động chốt bằng writer ở cuối.
     */
    public InvHeader findById(RequestContext context, Long id) {
        InvHeader header = repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, id));
        headerWriter.snapshot(header);
        return header;
    }

    public InvHeaderDTO getById(RequestContext context, Long id) {
        return repo.getById(context.getCompanyId(), id)
                .map(this::enrichWorkflowConfig)
                .orElseThrow(() -> new EntityNotFoundException(InvHeaderDTO.class, id));
    }

    /**
     * Đọc dòng của một phiếu trong transaction, đóng cursor rồi trả List cho các bước lập khóa/validation dùng lại.
     */
    public List<InvTransaction> findInvTransactions(
            RequestContext context,
            Long headerId
    ) {
        return transactionTemplate.execute(transactionStatus -> {
            try (Stream<InvTransaction> stream = invTransactionRepo
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
                // Snapshot lập khóa không giữ lại ở cache L1/OSIV để lần đọc dưới khóa lấy dữ liệu mới từ DB.
                return stream.peek(entityManager::detach).toList();
            }
        });
    }

    /**
     * Đọc dòng lô của mọi loại phiếu theo batch; không chỉ riêng Transfer.
     */
    public List<LotTransaction> findLotTransactions(
            RequestContext context,
            Long headerId
    ) {
        return transactionTemplate.execute(transactionStatus -> {
            try (Stream<LotTransaction> stream = lotTransactionRepo
                    .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
                return stream.peek(entityManager::detach).toList();
            }
        });
    }

    public List<WmsTaskLine> findWmsTaskLinesByRefHeaderCode(
            RequestContext context,
            String refHeaderCode
    ) {
        return transactionTemplate.execute(transactionStatus -> {
            try (Stream<WmsTaskLine> stream = wmsTaskLineRepo
                    .streamAllByCompanyIdAndRefHeaderCode(
                            context.getCompanyId(),
                            refHeaderCode
                    )) {
                return stream.peek(entityManager::detach).toList();
            }
        });
    }

    private InvHeaderDTO enrichWorkflowConfig(InvHeaderDTO dto) {
        if (dto == null) {
            return null;
        }
        dto.buildConfigWorkflow();
        return dto;
    }
}
