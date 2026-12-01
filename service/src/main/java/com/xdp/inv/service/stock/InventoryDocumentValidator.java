package com.xdp.inv.service.stock;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.projection.InventoryDocumentViolation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Collections;
import java.util.stream.Collectors;
import java.util.Optional;

/**
 * Guard dùng chung cho lưu/import/gửi duyệt và trước ghi sổ: cấu hình giá, trùng dòng và tồn item_site.
 * Chi tiết phải được ghi/flush trong transaction của caller; lỗi làm rollback toàn bộ thao tác.
 * Một SELECT kiểm cả batch, không query/save/API theo dòng. Kiểm kho/lô/lịch sử vẫn dùng guard hiện hữu.
 */
@Service
@RequiredArgsConstructor
@RegisterReflectionForBinding(InventoryDocumentValidator.Document.class)
public class InventoryDocumentValidator {

    private final ConfigService configService;
    private final InvTransactionRepo invTransactionRepo;
    private final ObjectMapper objectMapper;
    private final MdInventoryCatalog mdCatalog;

    /** Metadata nội bộ của ảnh cuối; không phải payload client và không cho client tự chọn bỏ kiểm tồn. */
    @Schema(hidden = true,
            description = "Metadata kiểm chứng từ được backend dựng từ header trong transaction hiện tại")
    public record Document(
            @Schema(description = "ID đầu phiếu nội bộ dùng giới hạn query") Long id,
            @Schema(description = "Mã phiếu dùng hiển thị lỗi") String code,
            @Schema(description = "Loại nghiệp vụ đã chuẩn hóa") String transaction,
            @Schema(description = "Backend xác định có cần kiểm tồn hiện tại theo trạng thái/loại phiếu")
            @JsonProperty("check_stock") boolean checkStock,
            @Schema(description = "Backend xác định có kiểm trùng dòng hay không (bỏ qua chứng từ có tham chiếu hoặc phiếu hủy)")
            @JsonProperty("check_duplicates") boolean checkDuplicates) {

        public Document(Long id, String code, String transaction, boolean checkStock) {
            this(id, code, transaction, checkStock, true);
        }

        public static Document of(InvHeader header) {
            return new Document(header.getId(), header.getCode(), header.getTransaction(),
                    shouldCheckStock(header.getStatus(), header.getRefType(),
                            HistoricalStockValidator.Document.of(header).consumesStock()),
                    shouldCheckDuplicates(header.getRefCode(), header.getRefType()));
        }

        public static Document of(InvHeaderDTO header) {
            return new Document(header.getId(), header.getCode(), header.getTransaction(),
                    shouldCheckStock(header.getStatus(), header.getRefType(),
                            HistoricalStockValidator.Document.of(header).consumesStock()),
                    shouldCheckDuplicates(header.getRefCode(), header.getRefType()));
        }

        private static boolean shouldCheckDuplicates(String refCode, String refType) {
            return StringUtils.isBlank(refCode)
                    && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(refType);
        }

        private static boolean shouldCheckStock(Integer status, String refType, boolean consumesStock) {
            // Job giá kỳ không xuất thêm lượng vật lý; giữ cùng ngoại lệ với guard lịch sử hiện hữu.
            // Chỉ bỏ phép trừ tồn hiện tại, không bỏ kiểm cấu hình hoặc trùng dòng của phiếu REPOST.
            return (ApplicationConstants.STATUS_NEW.equals(status)
                    || ApplicationConstants.STATUS_PENDING.equals(status))
                    && consumesStock && !ApplicationConstants.RefType.DOCUMENT_REPOST.getValue().equals(refType);
        }
    }

    public void validate(RequestContext context, Document document) {
        validate(context, List.of(document));
    }

    /** Header APPROVED đã trừ tồn trong calculation: chỉ kiểm cấp giá/trùng dòng, không trừ lượng lần hai. */
    public void validate(RequestContext context, List<Document> documents) {
        if (documents.isEmpty()) {
            return;
        }
        boolean company = configService.isCompany(context);

        String payload;
        String catalog;
        try {
            Set<Long> headerIds = documents.stream().map(Document::id).filter(Objects::nonNull).collect(Collectors.toSet());
            Set<Long> itemIds = headerIds.isEmpty() ? Set.of()
                    : invTransactionRepo.findInventoryDocumentItemIds(context.getCompanyId(), headerIds);
            Map<Long, ItemDTO> items = documents.stream().anyMatch(Document::checkStock)
                    ? mdCatalog.itemsWithExchangesByIds(context, itemIds) : mdCatalog.itemsByIds(context, itemIds);
            catalog = objectMapper.writeValueAsString(mdCatalog.itemConfigurations(items.values()));
            payload = objectMapper.writeValueAsString(documents);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot prepare Inventory document validation", failure);
        } catch (DataAccessException cause) {
            BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(cause);
            throw failure;
        }

        Optional<InventoryDocumentViolation> violation;
        try {
            // Native query nằm tại repository theo cấu trúc hệ thống; JPA tham gia transaction của caller.
            violation = invTransactionRepo.findInventoryDocumentViolation(context.getCompanyId(), company, payload, catalog);
        } catch (DataAccessException cause) {
            BusinessException failure = new BusinessException(
                    ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(cause);
            throw failure;
        }

        if (violation.isEmpty()) {
            return;
        }

        InventoryDocumentViolation error = violation.get();
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(context, Collections.singletonList(
                new Object[]{null, error.getSiteId(), error.getWarehouseId(), error.getLocationId()}));
        SiteDTO site = error.getSiteId() == null ? null : references.getSites().get(error.getSiteId());
        WarehouseDTO warehouse = error.getWarehouseId() == null ? null : references.getWarehouses().get(error.getWarehouseId());
        WarehouseLocationDTO location = error.getLocationId() == null ? null : references.getLocations().get(error.getLocationId());
        String siteCode = site == null ? null : site.getCode();
        String warehouseCode = warehouse == null ? null : warehouse.getCode();
        String locationCode = location == null ? null : location.getCode();
        if ("DUPLICATE".equals(error.getReason())) {
            throw new BusinessException(ValidationCode.inv_header_duplicate_item_storage,
                    text(error.getCode()), text(error.getItemCode()), text(siteCode),
                    text(warehouseCode), text(locationCode));
        }

        if ("SOURCE".equals(error.getReason())) {
            // Thông báo cấp giá có cụm riêng, không đưa tên bảng hoặc thông tin kỹ thuật của query ra UI.
            throw new BusinessException(ValidationCode.item_site_stock_source_invalid,
                    text(error.getCode()), text(error.getItemCode()), text(error.getItemName()),
                    text(siteCode), text(error.getUnit()));
        }

        throw new BusinessException(ValidationCode.item_site_stock_insufficient,
                text(error.getCode()), text(error.getItemCode()), text(error.getItemName()),
                text(siteCode), text(error.getRequired()), text(error.getAvailable()),
                text(error.getUnit()));
    }

    private static String text(Object value) {
        if (value instanceof BigDecimal number) {
            return number.stripTrailingZeros().toPlainString();
        }
        return value == null ? "-" : value.toString();
    }
}
