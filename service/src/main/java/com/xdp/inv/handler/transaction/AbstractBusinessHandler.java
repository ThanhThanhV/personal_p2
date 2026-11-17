package com.xdp.inv.handler.transaction;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.service.PackagingResolverService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Collections;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessageText;
import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class AbstractBusinessHandler<H extends BaseTransactionDTO> implements BusinessHandler<H> {

    @Autowired
    private MdItemExchangeService mdItemExchangeService;

    @Autowired
    private PackagingResolverService packagingBatchLoader;

    void configureQuantityPolicy(MdItemExchangeService mdItemExchangeService) {
        this.mdItemExchangeService = mdItemExchangeService;
    }

    @Override
    public void processBusiness(
            RequestContext context,
            InvHeader header,
            TransactionRequest<H> request,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (header == null || request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        // refResponse và infoMessages là context/output nội bộ do handler cha
        // khởi tạo, không phải field bắt buộc của payload. Map rỗng nghĩa là dữ
        // liệu hợp lệ; chỉ null mới là contract xử lý không hợp lệ.
        if (refResponse == null || infoMessages == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        if (request.getTransactions() == null) {
            request.setTransactions(Collections.emptyList());
        }
        boolean showError = request.isShowError();
        if (packagingBatchLoader != null) {
            refResponse.setPackagingSnapshot(packagingBatchLoader.prepare(context, request.getTransactions(), refResponse));
        }

        for (H record : request.getTransactions()) {
            if (record == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
            try {
                if (validateCommon(header, record, showError, infoMessages)) {
                    if (validateQuantityPolicy(context, record, refResponse, showError, infoMessages)) {
                        // Kiểm ngay trong lượt validate sẵn có, trước phân bổ lô/tài khoản/nghiệp vụ dòng.
                        // Resolver chỉ dùng các map đã nạp batch, nhận cùng khóa dù FE gửi code hay ID.
                        if (!refResponse.getItemStorageDuplicates().add(record, refResponse)) {
                            Long checkId = record.getCheckId() != null ? record.getCheckId() : record.getId();
                            if (checkId == null) {
                                checkId = SnowflakeId.getInstance().nextId();
                                record.setCheckId(checkId);
                            }
                            handleInfoMessages(showError, infoMessages, checkId, "item",
                                    ApplicationConstants.ValidationCode.inv_header_duplicate_item_storage,
                                    ValidateUtils.ItemStorageDuplicates.messageArgs(
                                            header.getCode(), record, refResponse));
                            continue;
                        }
                        processRecord(context, header, record, refResponse, showError, infoMessages);
                    }
                }
            } catch (BusinessException e) {
                throw e;
            }
        }
    }

    private boolean validateQuantityPolicy(
            RequestContext context,
            H record,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        ItemDTO item = ValidateUtils.resolveByCodeThenId(
                record.getItemCode(), record.getItemId(),
                refResponse.getItemDTOMap(), refResponse.getItemDTOByIdMap());
        ApplicationConstants.ValidationCode itemError = ValidateUtils.inventoryItemError(item);
        if (itemError != null) {
            handleInfoMessages(showError, infoMessages,
                    record.getCheckId() != null ? record.getCheckId() : record.getId(), "item",
                    itemError, item.getCode());
            return false;
        }
        if (item == null || item.getUnit() == null || record.getQuantity() == null
                || record.getQuantity().compareTo(BigDecimal.ZERO) == 0) {
            return true;
        }
        String baseUnit = CodeValidator.validateAndNormalizeUnit(item.getUnit());
        // Giao dich tao truc tiep trong Inventory duoc phep bo unit. Khi do BE
        // phai dung don vi goc cua Item; rieng luong sync ben ngoai van bat buoc
        // truyen unit de phat hien du lieu hai he thong bi lech.
        if (record.getUnit() == null) {
            record.setUnit(baseUnit);
        }
        record.setUnitBase(baseUnit);
        if (mdItemExchangeService == null) {
            return true;
        }
        try {
            record.setBaseQuantity(mdItemExchangeService.convertQuantity(
                    item.getId(), record.getUnit(), baseUnit, record.getQuantity(), item));
        } catch (BusinessException exception) {
            if (!showError) {
                throw exception;
            }
            handleInfoMessageText(true, infoMessages,
                    record.getCheckId() != null ? record.getCheckId() : record.getId(), "quantity",
                    MessageContext.getMessage(exception.getMessage(), exception.getArgs()));
            return false;
        }
        return true;
    }

    protected abstract void processRecord(
            RequestContext context,
            InvHeader header,
            H record,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    );

    /**
     * Validate va chuan hoa unit tuy chon cua mot dong transaction.
     * Null duoc giu nguyen de validateQuantityPolicy lay don vi goc cua Item cho
     * giao dich noi bo; chuoi rong hoac chi co khoang trang van la loi.
     */
    protected boolean validateAndNormalizeUnit(
            String unit,
            Consumer<String> normalizedUnitSetter,
            Long checkId,
            String field,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (unit == null) {
            return true;
        }

        if (!showError) {
            normalizedUnitSetter.accept(CodeValidator.validateAndNormalizeUnit(unit));
            return true;
        }

        String message = CodeValidator.checkValidateUnit(unit);
        if (message != null) {
            handleInfoMessageText(true, infoMessages, checkId, field, message);
            return false;
        }

        normalizedUnitSetter.accept(CodeValidator.normalizeUnit(unit));
        return true;
    }

    protected boolean validateCommon(
            InvHeader header,
            H record,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Long checkId = record.getCheckId() != null ? record.getCheckId() : record.getId();
        boolean validUnit = validateAndNormalizeUnit(
                record.getUnit(), record::setUnit,
                checkId, "unit", showError, infoMessages
        );

        if (ObjectUtils.isEmpty(record.getItemCode()) && record.getItemId() == null) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_item_code
            );
        }
        //  Kiem tra co phai Loai dieu chinh khong?
        boolean isAdjust = header.getTransaction().contains(ApplicationConstants.TransactionType.ADJ.getValue());

        if (!isAdjust && (ObjectUtils.isEmpty(record.getQuantity()) || record.getQuantity().compareTo(BigDecimal.ZERO) <= 0)) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity
            );
        }

        return validUnit;
    }

    protected String buildGITransactionKey(InvTransactionDTO dto) {
        return StringUtils.buildMultiKey(
                dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId(),
                dto.getItemId(), dto.getUnit(), dto.getQuantity()
        );
    }

    protected String buildTransactionKey(InvTransactionDTO dto) {
        return StringUtils.buildMultiKey(
                dto.getSiteId(), dto.getWarehouseId(),
                dto.getItemId(), dto.getUnit(), dto.getQuantity()
        );
    }

}
