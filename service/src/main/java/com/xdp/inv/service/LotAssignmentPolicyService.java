package com.xdp.inv.service;

import com.xdp.inv.dto.response.EligibleLotCatalogResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotCatalogRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Chụp cấu hình useManualLot của Item và chuẩn hóa dòng GR khi lưu nháp/import.
 * Việc bật/tắt trên Item không sửa catalog, binding, LotMaster hoặc chứng từ đã duyệt.
 */
@Service
@RequiredArgsConstructor
public class LotAssignmentPolicyService {

    private final ItemRepo itemRepo;
    private final LotCatalogRepo catalogRepo;

    /**
     * AUTO xóa lựa chọn lô do client gửi. MANUAL bắt buộc catalog đang hiệu lực
     * và chưa bind nơi khác hoặc đã bind đúng Item–Site–Warehouse.
     *
     * @return null nếu hợp lệ, ngược lại là mã lỗi để form/import gắn đúng dòng
     */
    @Transactional(readOnly = true)
    public ApplicationConstants.ValidationCode applyDraftPolicy(
            RequestContext context, Instant transactionTime, InvTransactionDTO transaction) {
        return applyPolicy(context, transactionTime, transaction, false);
    }

    /** Import GR nhận mã catalog từ file, không yêu cầu người dùng biết ID nội bộ. */
    @Transactional(readOnly = true)
    public ApplicationConstants.ValidationCode applyImportDraftPolicy(
            RequestContext context, Instant transactionTime, InvTransactionDTO transaction) {
        return applyPolicy(context, transactionTime, transaction, true);
    }

    private ApplicationConstants.ValidationCode applyPolicy(
            RequestContext context, Instant transactionTime, InvTransactionDTO transaction,
            boolean importByCode) {
        Item item = itemRepo.findByCompanyIdAndId(context.getCompanyId(), transaction.getItemId())
                .filter(value -> Objects.equals(value.getStatus(), Constants.ENTITY_ACTIVE))
                .orElse(null);
        boolean manual = item != null && Boolean.TRUE.equals(item.getUseManualLot());
        transaction.setUseManualLot(manual);
        transaction.setLotId(null);

        if (!manual) {
            transaction.setSelectedLotCatalogId(null);
            transaction.setSelectedLotCatalogCode(null);
            transaction.setLotCode(null);
            return null;
        }
        if (importByCode) {
            String rawCode = transaction.getSelectedLotCatalogCode();
            if (rawCode == null || rawCode.isBlank()) {
                transaction.setSelectedLotCatalogId(null);
                return ApplicationConstants.ValidationCode.lot_policy_manual_catalog_required;
            }
            if (CodeValidator.checkValidate(rawCode) != null) {
                transaction.setSelectedLotCatalogId(null);
                return ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible;
            }
            String normalizedCode = CodeValidator.normalizeCode(rawCode);
            transaction.setSelectedLotCatalogCode(normalizedCode);
            var catalog = catalogRepo.findByCompanyIdAndNormalizedCode(
                    context.getCompanyId(), normalizedCode).orElse(null);
            if (catalog == null) {
                transaction.setSelectedLotCatalogId(null);
                return ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible;
            }
            transaction.setSelectedLotCatalogId(catalog.getId());
        }
        if (transaction.getSelectedLotCatalogId() == null) {
            return ApplicationConstants.ValidationCode.lot_policy_manual_catalog_required;
        }
        if (transactionTime == null || transaction.getSiteId() == null || transaction.getWarehouseId() == null) {
            return ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible;
        }
        List<EligibleLotCatalogResponse> eligible = catalogRepo.findEligible(
                context.getCompanyId(), transaction.getItemId(), transaction.getSiteId(),
                transaction.getWarehouseId(), transaction.getLocationId(), transactionTime);
        boolean selected = eligible.stream().anyMatch(value ->
                Objects.equals(value.catalogId(), transaction.getSelectedLotCatalogId()));
        return selected ? null : ApplicationConstants.ValidationCode.lot_policy_catalog_not_eligible;
    }
}
