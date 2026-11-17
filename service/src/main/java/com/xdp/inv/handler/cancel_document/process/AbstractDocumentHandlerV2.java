package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.handler.cancel_document.DocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvAccountingRepo;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Khung xử lý chung cho luồng hủy chứng từ V2 của GR và GI.
 *
 * <p>Luồng tạo luôn kiểm tra toàn bộ chứng từ nguồn, kỳ kế toán, dữ liệu tồn kho,
 * lô và hóa đơn AP trước khi tạo bất kỳ bản ghi hủy nào. Luồng duyệt giao phần
 * tính toán cho từng nghiệp vụ, sau đó ghi toàn bộ kế hoạch trong một transaction.</p>
 */
@Slf4j
public abstract class AbstractDocumentHandlerV2 implements DocumentHandler {

    @Autowired
    protected CancellationSourceLoader sourceLoader;
    @Autowired
    protected CancellationLockManager lockManager;
    @Autowired
    protected CancellationPlanWriter planWriter;
    @Autowired
    protected InvHeaderRepo headerRepo;
    @Autowired
    protected InvTransactionRepo transactionRepo;
    @Autowired
    protected InvAccountingRepo accountingRepo;
    @Autowired
    protected LotTransactionRepo lotTransactionRepo;
    @Autowired
    protected SupportService supportService;
    @Autowired
    protected IntegrationService integrationService;
    @Autowired
    protected AccountUsageValidator accountUsageValidator;
    @Autowired
    protected SerialFacade serialFacade;

    protected InvHeaderService headerService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    /**
     * Kiểm tra một chứng từ nguồn bằng đúng bộ quy tắc mà thao tác tạo phiếu hủy sử dụng.
     */
    @Override
    @Transactional(readOnly = true)
    public void checkValidate(RequestContext context, InvHeader header) {
        if (header == null) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found);
        }
        List<InvHeaderDTO> headers = List.of(MapperUtils.copy(header, new InvHeaderDTO()));
        checkOpenPeriods(context, headers);
        CancellationSourceData source = sourceLoader.load(context, headers, false);
        validate(context, source, false);
        planWriter.validate(context, calculate(context, source));
    }

    /**
     * Tạo phiếu hủy sau khi đã kiểm tra xong toàn bộ lô/chứng từ trong yêu cầu.
     * Phương thức này chỉ tạo header, transaction, accounting và lot_transaction đảo;
     * số dư tồn kho chỉ thay đổi khi phiếu hủy được duyệt.
     */
    @Override
    @Transactional
    public void create(RequestContext context, List<InvHeaderDTO> headers, String action) {
        DocumentResult creation = prepareCreation(context, headers, action, true);
        saveCreationDetails(context, creation);
        transactionRepo.flush();
        headerWriter().saveAll(context,
                creation.getHeaders().stream().map(header -> InvHeaderWriter.toDTO(header, true)).toList());
    }

    /**
     * POS tạo và đảo tồn trong một command, không lưu các trạng thái NEW/PENDING tạm.
     */
    @Override
    @Transactional
    public List<InvHeaderDTO> createAndApprove(RequestContext context, List<InvHeaderDTO> headers) {
        // POS duyệt ngay trong cùng transaction; planner ở approved kiểm trước ghi tồn, không chạy thử hai lần.
        DocumentResult creation = prepareCreation(context, headers, "cancel", false);
        saveCreationDetails(context, creation);
        transactionRepo.flush();
        List<InvHeaderDTO> cancels = creation.getHeaders().stream().map(header -> {
            InvHeaderDTO dto = InvHeaderWriter.toDTO(header, true);
            dto.setStatus(ApplicationConstants.STATUS_APPROVED);
            return dto;
        }).toList();
        approved(context, cancels);
        return cancels;
    }

    protected InvHeaderWriter headerWriter() {
        return StaticContextAccessor.getBean(InvHeaderWriter.class);
    }

    private DocumentResult prepareCreation(RequestContext context, List<InvHeaderDTO> headers,
                                           String action, boolean validateReplay) {
        checkHeaders(headers);
        // Chặn hai request cùng tạo phiếu hủy cho một chứng từ nguồn.
        lockManager.lockHeaders(context, headers);
        Set<String> sourceCodes = new HashSet<>();
        for (InvHeaderDTO header : headers) {
            if (!Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                    || Boolean.TRUE.equals(header.getCanceled())
                    || ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_action_transaction_canceled);
            }
            if (!getType().equalsIgnoreCase(header.getTransaction())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_action_transaction_only_warehouse);
            }
            if (header.getCode() == null || header.getId() == null) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_found);
            }
            sourceCodes.add(header.getCode());
        }
        if (!"repost".equalsIgnoreCase(action)
                && headerRepo.existsAllByCompanyIdAndRefCodeInAndStatusIn(
                context.getCompanyId(), sourceCodes, ApplicationConstants.ALLOW_STATUS)) {
            throw new BusinessException(ValidationCode.inv_header_validate_exists_ref_code);
        }
        checkOpenPeriods(context, headers);
        CancellationSourceData source = sourceLoader.load(context, headers);

        // Hủy/repost đều phải bắt lỗi nguồn và timeline trước khi tạo mã hoặc ghi chi tiết.
        // Ngoại lệ mã tham chiếu của job giá kỳ không phải quyền bỏ kiểm tồn/lô/AP/WAC.
        validate(context, source, true);
        if (validateReplay) {
            // Dùng ngày, lượng và giá của chính phiếu nguồn để mô phỏng movement đảo trước mọi lần ghi.
            // calculate chỉ sửa bản sao master/history; planner đọc cùng timeline/WAC như lúc duyệt.
            planWriter.validate(context, calculate(context, source));
        }

        DocumentResult creation = new DocumentResult();
        for (InvHeaderDTO sourceHeader : headers) {
            InvHeader cancelHeader = InvHeader.ofDocumentCancel(context, sourceHeader);
            cancelHeader.setCode(headerService().generateCancelCode(context, sourceHeader));
            // flag cancel by job
            if ("repost".equalsIgnoreCase(action)) {
                cancelHeader.setRefType(ApplicationConstants.RefType.DOCUMENT_REPOST.getValue());
            }
            creation.getHeaders().add(cancelHeader);
            for (InvTransactionDTO sourceTx : source.transactionsByHeader()
                    .getOrDefault(sourceHeader.getId(), List.of())) {
                InvTransaction cancelTx = InvTransaction.ofDocumentCancel(
                        context, sourceHeader, cancelHeader, sourceTx);
                creation.getTransactions().add(cancelTx);
                for (AccountResponse account : source.accountsByTransaction()
                        .getOrDefault(sourceTx.getId(), List.of())) {
                    InvAccounting reverse = InvAccounting.ofDocumentCancel(context, account);
                    reverse.setInvTransactionId(cancelTx.getId());
                    creation.getAccountings().add(reverse);
                }
                buildCreationDetails(context, sourceHeader, sourceTx, cancelHeader, cancelTx, creation);
            }
        }
        return creation;
    }

    /**
     * Duyệt phiếu hủy: tính kết quả nghiệp vụ trong bộ nhớ rồi chuyển cho writer
     * lập lại toàn bộ chuỗi lịch sử và ghi một lần trong transaction hiện tại.
     */
    @Override
    @Transactional
    public void approved(RequestContext context, List<InvHeaderDTO> cancelHeaders) {
        checkHeaders(cancelHeaders);
        lockManager.lockHeaders(context, cancelHeaders);
        if (cancelHeaders.stream().allMatch(InvHeaderDTO::isNew)) {
            lockManager.ensureNewApprovable(context, cancelHeaders);
        } else {
            lockManager.ensureApprovable(context, cancelHeaders);
        }
        for (InvHeaderDTO header : cancelHeaders) {
            if (!ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType())
                    || !getType().equalsIgnoreCase(header.getTransaction())) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_action_transaction_cancel_document);
            }
        }
        checkOpenPeriods(context, cancelHeaders);
        // Advisory lock đã lấy trước lần đọc nên các luồng thay đổi tồn kho chính thức
        // đều phải chờ; chỉ nạp một lần rồi khóa chính xác các hàng liên quan.
        CancellationSourceData source = sourceLoader.load(context, cancelHeaders, false);
        lockManager.lockInventory(context, source);
        validate(context, source, false);
        DocumentResult calculated = calculate(context, source);
        // Serial phai duoc hoan tac trong cung transaction voi ton kho. Neu vi tri
        // serial khong con hop le thi toan bo thao tac duyet huy phai rollback.
        serialFacade.reverseDocuments(context, cancelHeaders);
        boolean skipGl = CancellationExecutionContext.skipGl();
        planWriter.write(context, cancelHeaders, calculated, (ctx, headers, result) -> {
            if (skipGl) {
                CancellationExecutionContext.withoutGl(
                        () -> afterInventoryCommitted(ctx, headers, result));
            } else {
                afterInventoryCommitted(ctx, headers, result);
            }
        });
    }

    /**
     * Kiểm tra điều kiện riêng của GR/GI; tuyệt đối không ghi dữ liệu tại đây.
     */
    protected abstract void validate(RequestContext context, CancellationSourceData source, boolean creating);

    protected abstract void buildCreationDetails(
            RequestContext context, InvHeaderDTO sourceHeader, InvTransactionDTO sourceTransaction,
            InvHeader cancelHeader, InvTransaction cancelTransaction, DocumentResult creation);

    /**
     * Tạo snapshot đảo và lịch sử mới của nghiệp vụ; chưa thực hiện repository save.
     */
    protected abstract DocumentResult calculate(RequestContext context, CancellationSourceData source);

    protected void afterInventoryCommitted(RequestContext context, List<InvHeaderDTO> headers,
                                           DocumentResult result) {
        if (!CancellationExecutionContext.skipGl()) {
            headers.forEach(header -> integrationService.syncCancelErpGL(context, header));
        }
    }

    private void saveCreationDetails(RequestContext context, DocumentResult result) {
        accountUsageValidator.validateEntities(
                context, result.getAccountings(), "CancelDocumentV2.create");
        transactionRepo.saveAll(result.getTransactions());
        if (!result.getAccountings().isEmpty()) {
            accountingRepo.saveAll(result.getAccountings());
        }
        if (!result.getLotTransactions().isEmpty()) {
            lotTransactionRepo.saveAll(result.getLotTransactions());
        }
    }

    private void checkHeaders(List<InvHeaderDTO> headers) {
        if (headers == null || headers.isEmpty()) {
            throw new BusinessException(ValidationCode.request_required);
        }
    }

    /**
     * Dịch vụ kỳ gọi hai API MD cho mỗi lần kiểm tra. Chỉ gọi một lần cho mỗi kỳ
     * xuất hiện trong batch thay vì gọi lại theo từng header.
     */
    private void checkOpenPeriods(RequestContext context, List<InvHeaderDTO> headers) {
        Map<String, InvHeaderDTO> representativeByPeriod = new LinkedHashMap<>();
        for (InvHeaderDTO header : headers) {
            String key = header.getPeriod() == null
                    ? Objects.toString(header.getTransDate()) : header.getPeriod();
            representativeByPeriod.putIfAbsent(key, header);
        }
        representativeByPeriod.values().forEach(header -> supportService.checkIsOpenPeriod(
                context, ApplicationConstants.MODULE_ID.INV, header.getTransDate()));
    }
}
