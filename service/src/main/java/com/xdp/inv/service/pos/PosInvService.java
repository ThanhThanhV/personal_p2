package com.xdp.inv.service.pos;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.erp.AccountRefDTO;
import com.xdp.md.sdk.dto.erp.ErpAccountDTO;
import com.xdp.md.sdk.dto.erp.TransCoaDTO;
import com.xdp.mrp.sdk.api.SharedBomAPI;
import com.xdp.mrp.sdk.dto.search.BomSharedSearch;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.pos.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.xdp.scm_inv.sdk.dto.pos.PosEventConstants.*;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;

/**
 * Service xử lý luồng tạo/hủy phiếu kho từ POS events (Kafka consumer).
 * <p>
 * Cập nhật trạng thái DoHeader qua Spring ApplicationEvent (PosStatusEvent):
 * - Publish event TRONG transaction → @TransactionalEventListener(AFTER_COMPLETION)
 * fire SAU khi TX commit/rollback → không double-connection pool.
 * - SUCCESS event publish cuối try block → fire sau commit.
 * - ERROR event publish trong catch block → fire sau rollback.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PosInvService {

    private final MdInventoryCatalog mdCatalog;

    private final InvHeaderService invHeaderService;
    private final InvHeaderRepo invHeaderRepo;
    private final ItemSiteRepo itemSiteRepo;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final ApplicationEventPublisher eventPublisher;
    private final SharedBomAPI sharedBomAPI;
    private final MrpService mrpService;
    private final ErpMdModuleService erpMdModuleService;
    private final AccountUsageValidator accountUsageValidator;

    // ==================== CREATE ====================

    @Transactional
    public void processCreate(Long companyId, String userId, DoHeaderDTO doHeaderDTO) {
        String billId = doHeaderDTO.getBillId();
        boolean warehouse = PosEventConstants.INTEGRATION_STATUS_SUCCESS.equals(doHeaderDTO.getWarehouseStatus());
        if (warehouse) {
            log.info("---> PosInvService.processCreate() ---> warehouse already SUCCESS, skip. billId={}", billId);
            return;
        }

        boolean exists = invHeaderRepo.existsByCompanyIdAndBillIdAndTransType(companyId, billId, TransactionType.GI_POS.getValue())
                || invHeaderRepo.existsByCompanyIdAndBillIdAndTransType(companyId, billId, TransactionType.GI_SO.getValue());
        if (exists) {
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_ERROR, "Kho đã tồn tại với billId: " + billId);
            log.warn("---> PosInvService.processCreate() ---> Phiếu đã tồn tại, skip. billId={}", billId);
            return;
        }

        try {
            RequestContext context = RequestContext.of(companyId, userId);

            List<InvTransactionDTO> transactionDTOs = buildInvTransactions(context, doHeaderDTO);

            InvHeaderDTO headerDTO = buildInvHeaderDTO(context, doHeaderDTO);

            if (transactionDTOs.isEmpty()) {
                log.info("---> PosInvService.processCreate() ---> All items ignored goods types, skip. billId={}", billId);
                // Publish event - sẽ fire sau khi TX commit
                publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_SUCCESS, null);
                return;
            }

            TransactionRequest<InvTransactionDTO> transactionRequest = new TransactionRequest<>();
            Set<String> postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                    context, "PosInvService.processCreate");
            transactionRequest.setPostableAccountCodes(postableAccountCodes);
            transactionRequest.setTransactions(transactionDTOs);

            InvHeader invHeader = invHeaderService.prepareInvHeaderForPos(context, headerDTO, transactionRequest, TransactionType.GI_POS.getValue());

            InvHeaderDTO approvedDTO = InvHeaderWriter.toDTO(invHeader, true);
            invHeaderService.processSyncForPos(
                    context, approvedDTO, ApplicationConstants.STATUS_NEW, postableAccountCodes);

            log.info("---> PosInvService.processCreate() ---> APPROVED + GL synced. invHeaderId={}, billId={}", invHeader.getId(), billId);

            // Publish SUCCESS — fire sau khi TX commit
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_SUCCESS, null);

        } catch (Exception e) {
            log.error("---> PosInvService.processCreate() ---> Error: {}", e.getMessage(), e);
            // Publish ERROR — fire sau khi TX rollback
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_ERROR, "Lỗi luồng xuất NVL kho " + e.getMessage());
            throw e;
        }
    }

    // ==================== CANCEL ====================

    @Transactional
    public void processCancel(PosEventMessage message) {
        List<DoHeaderDTO> payloads = message.getPayloads();
        if (payloads == null || payloads.isEmpty()) {
            log.warn("---> PosInvService.processCancel() ---> payloads null/rỗng, skip. traceId={}", message.getTraceId());
            return;
        }
        DoHeaderDTO doHeaderDTO = payloads.get(0);
        Long companyId = message.getCompanyId();
        String userId = message.getUserId();
        String billId = doHeaderDTO.getBillId();

        log.info("---> PosInvService.processCancel() ---> billId={}, traceId={}", billId, message.getTraceId());

        try {
            Optional<InvHeader> invHeaderOpt = invHeaderRepo.findActiveByCompanyIdAndBillId(companyId, billId, GI_POS_TRANS_CODE, TransactionType.GI_POS.getValue(), ApplicationConstants.STATUS_APPROVED);
            if (!invHeaderOpt.isPresent()) {
                invHeaderOpt = invHeaderRepo.findActiveByCompanyIdAndBillId(companyId, billId, GI_POS_TRANS_CODE, TransactionType.GI_SO.getValue(), ApplicationConstants.STATUS_APPROVED);
            }
            if (!invHeaderOpt.isPresent()) {
                log.info("---> PosInvService.processCancel() ---> No active warehouse slip found, skip. billId={}", billId);
                return;
            }
            InvHeader invHeader = invHeaderOpt.get();

            if (!ApplicationConstants.STATUS_APPROVED.equals(invHeader.getStatus())) {
                throw new BusinessException(
                        "Phiếu xuất kho chưa được duyệt, không thể hủy. billId=" + billId
                                + ", status=" + invHeader.getStatus());
            }

            RequestContext context = RequestContext.of(companyId, userId);
            invHeaderService.createAndApproveCancelDocumentForPos(context, invHeader);

            log.info("---> PosInvService.processCancel() ---> Cancel done. billId={}, code={}", billId, invHeader.getCode());

            // Publish CANCELLED — fire sau khi TX commit
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_CANCELLED, null);

        } catch (Exception e) {
            log.error("---> PosInvService.processCancel() ---> Error: {}", e.getMessage(), e);
            // Publish ERROR — fire sau khi TX rollback
            publishStatus(companyId, billId, DoField.WAREHOUSE, PosEventConstants.INTEGRATION_STATUS_ERROR, e.getMessage());
            throw e;
        }
    }

    // ==================== Mapping helpers ====================

    /**
     * Map DoHeaderDTO → InvHeaderDTO cho loại giao dịch GI-POS.
     */
    private InvHeaderDTO buildInvHeaderDTO(RequestContext context, DoHeaderDTO doHeaderDTO) {
        InvHeaderDTO dto = new InvHeaderDTO();
        dto.setTransType(TransactionType.GI_POS.getValue());
        dto.setTransaction(PosEventConstants.GI_TRANSACTION);     // "GI"
        dto.setTransCode(GI_POS_TRANS_CODE);
        dto.setTransDate(doHeaderDTO.getDeliDate() != null ? doHeaderDTO.getDeliDate().toInstant() : null);
        dto.setDocumentDate(doHeaderDTO.getDeliDate() != null ? doHeaderDTO.getDeliDate().toInstant() : null);
        dto.setCurrency("VND");

        // code = POS-{4RANDOM}-{billId} để đảm bảo unique; tra cứu dùng billId field
        dto.setCode(buildInvCode(doHeaderDTO.getBillId()));
        dto.setInvoiceNo(doHeaderDTO.getBillId()); // số hóa đơn tham chiếu
        dto.setBillId(doHeaderDTO.getBillId()); // Bill ID tham chiếu
        dto.setDescription(doHeaderDTO.getBillId());
        dto.setApplication(PosEventConstants.POS_APPLICATION);
        dto.setStatus(ApplicationConstants.STATUS_APPROVED);
        return dto;
    }

    private List<InvTransactionDTO> buildInvTransactions(RequestContext context, DoHeaderDTO doHeaderDTO) {
        Long companyId = context.getCompanyId();
        List<DoDetailsDTO> items = doHeaderDTO.getDetails();

        if (ObjectUtils.isEmpty(items)) {
            throw new BusinessException(
                    "Danh sách chi tiết phiếu POS không được để trống. billId=" + doHeaderDTO.getBillId());
        }

        // Loại hàng hóa thuộc 4 loại này  FG001, FG002, TPDU001, TPDV001;  thì ko tính kho
        Set<Long> ignoredGoodsTypeIds = mdCatalog.categoriesByTypeAndCodes(
                        context, "goods-type", PosEventConstants.IGNORED_GOODS_TYPE_CODES).values().stream()
                .map(CategoryDetailsDTO::getId).collect(Collectors.toSet());

        Set<Long> itemIds = items.stream().map(DoDetailsDTO::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ItemDTO> itemMap = mdCatalog.itemsByIds(context, itemIds);

        Set<Long> warehouseIds = items.stream().map(DoDetailsDTO::getInvOrganizationId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, WarehouseDTO> warehouseMap = mdCatalog.warehousesByIds(context, warehouseIds);

        Set<Long> siteIds = warehouseMap.values().stream()
                .map(WarehouseDTO::getSiteId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, SiteDTO> siteMap = mdCatalog.sitesByIds(context, siteIds);

        Set<Long> goodsGroupIds = itemMap.values().stream()
                .map(ItemDTO::getGoodsGroupId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, CategoryDetailsDTO> goodsGroupCategoryMap = goodsGroupIds.isEmpty() ? Map.of() :
                mdCatalog.categoriesByTypeAndIds(context, "goods-group", goodsGroupIds);

        // Validate toàn bộ trước khi map — gom hết lỗi cùng lúc
        validateGoodsGroupAccounts(items, itemMap, goodsGroupCategoryMap, ignoredGoodsTypeIds, doHeaderDTO.getBillId());

        return items.stream()
                .filter(detail -> !Boolean.TRUE.equals(detail.getGift())) // bỏ quà tặng (không tính kho)
                .filter(detail -> {
                    ItemDTO item = itemMap.get(detail.getItemId());
                    Long goodsTypeId = item != null ? item.getGoodsTypeId() : null;
                    return goodsTypeId == null || !ignoredGoodsTypeIds.contains(goodsTypeId);
                })
                .map(detail -> {
                    InvTransactionDTO txDTO = new InvTransactionDTO();
                    txDTO.setCompanyId(companyId);
                    txDTO.setId(SnowflakeId.getInstance().nextId());

                    ItemDTO item = itemMap.get(detail.getItemId());
                    if (item != null) {
                        txDTO.setItemId(item.getId());
                        txDTO.setItemCode(item.getCode());
                        txDTO.setPricingMethod(item.getPricingMethod());
                    }

                    txDTO.setQuantity(detail.getQuantity());

                    WarehouseDTO warehouse = warehouseMap.get(detail.getInvOrganizationId());
                    if (warehouse != null) {
                        txDTO.setWarehouseId(warehouse.getId());
                        txDTO.setSiteId(warehouse.getSiteId());
                        txDTO.setWarehouseCode(warehouse.getCode());
                        txDTO.setLocationCode(null);
                        // siteCode cần thiết để lot query filter đúng (site.code IN :siteCodes)
                        SiteDTO site = siteMap.get(warehouse.getSiteId());
                        if (site != null) {
                            txDTO.setSiteCode(site.getCode());
                        }
                    }

                    CategoryDetailsDTO goodsGroupCategory = goodsGroupCategoryMap.get(item.getGoodsGroupId());
                    txDTO.setDebit((goodsGroupCategory.getInfo() == null ? null : goodsGroupCategory.getInfo().getCogsAccount())); // Nợ Tài khoản giá vốn
                    txDTO.setCredit((goodsGroupCategory.getInfo() == null ? null : goodsGroupCategory.getInfo().getAccountId())); // Có Tài khoản kho

                    txDTO.setUnit(detail.getConvertUnitCode());
                    txDTO.setUnitCost(detail.getUnitPrice() != null ? detail.getUnitPrice() : BigDecimal.ZERO);
                    txDTO.setTotalAmount(detail.getTotalPrice());

                    return txDTO;
                })
                .collect(Collectors.toList());
    }

    /**
     * Validate tài khoản kế toán cho toàn bộ item trước khi xử lý.
     * Gom tất cả lỗi của mọi item/nhóm hàng rồi ném một lần — không dừng sớm.
     */
    private void validateGoodsGroupAccounts(
            List<DoDetailsDTO> details,
            Map<Long, ItemDTO> itemMap,
            Map<Long, CategoryDetailsDTO> goodsGroupCategoryMap,
            Set<Long> ignoredGoodsTypeIds,
            String billId
    ) {
        StringBuilder errors = new StringBuilder();
        int line = 0;

        for (DoDetailsDTO detail : details) {
            line++;
            if (Boolean.TRUE.equals(detail.getGift())) continue;

            Long itemId = detail.getItemId();
            ItemDTO item = itemMap.get(itemId);

            if (item == null) {
                errors.append(String.format("[Dòng %d] Không tìm thấy hàng hóa itemId=%s trong hệ thống kho.%n", line, itemId));
                continue;
            }

            Long goodsTypeId = item.getGoodsTypeId();
            if (goodsTypeId != null && ignoredGoodsTypeIds.contains(goodsTypeId)) continue; // loại hàng bỏ qua kho

            Long goodsGroupId = item.getGoodsGroupId();
            if (goodsGroupId == null) {
                errors.append(String.format("[Dòng %d] Hàng hóa itemId=%s chưa được gán nhóm hàng hóa (goodsGroup) — không xác định được tài khoản kế toán.%n", line, itemId));
                continue;
            }

            CategoryDetailsDTO goodsGroup = goodsGroupCategoryMap.get(goodsGroupId);
            if (goodsGroup == null) {
                errors.append(String.format("[Dòng %d] Không tìm thấy nhóm hàng hóa goodsGroupId=%s của hàng hóa itemId=%s.%n", line, goodsGroupId, itemId));
                continue;
            }

            String groupLabel = "Nhóm hàng '" + goodsGroup.getCode() + "' (id=" + goodsGroupId + ")";
            if ((goodsGroup.getInfo() == null ? null : goodsGroup.getInfo().getCogsAccount()) == null) {
                errors.append(String.format("[Dòng %d] %s chưa cấu hình tài khoản giá vốn (cogsAccount). itemId=%s.%n", line, groupLabel, itemId));
            }
            if ((goodsGroup.getInfo() == null ? null : goodsGroup.getInfo().getAccountId()) == null) {
                errors.append(String.format("[Dòng %d] %s chưa cấu hình tài khoản kho (accountId). itemId=%s.%n", line, groupLabel, itemId));
            }
        }

        if (!errors.isEmpty()) {
            throw new BusinessException("Phiếu POS billId=" + billId + " có lỗi cấu hình tài khoản kế toán:\n" + errors.toString().stripTrailing());
        }
    }

    /**
     * Tạo mã phiếu InvHeader cho luồng POS.
     * Format: POS-{4RANDOM}-{billId} — đảm bảo code unique trên hệ thống.
     */
    private String buildInvCode(String billId) {
        String random = UUID.randomUUID().toString().replace("-", "").substring(0, 4).toUpperCase();
        return "POS-" + random + "-" + billId;
    }

    private void publishStatus(Long companyId, String billId, DoField field, String status, String errorMessage) {
        eventPublisher.publishEvent(new PosStatusEvent(this, companyId, billId, field, status, errorMessage));
    }

    // ==================== BOM CREATE ====================

    @Transactional
    public void processBomCreate(Long companyId, String userId, DoHeaderDTO doHeaderDTO) {
        String billId = doHeaderDTO.getBillId();
        RequestContext context = RequestContext.of(companyId, userId);

        if (PosEventConstants.INTEGRATION_STATUS_SUCCESS.equals(doHeaderDTO.getBomStatus())) {
            log.info("---> PosInvService.processBomCreate() ---> BOM already SUCCESS, skip. billId={}", billId);
            return;
        }

        try {
            List<DoDetailsDTO> details = doHeaderDTO.getDetails();
            if (ObjectUtils.isEmpty(details)) {
                publishBomStatus(companyId, billId, PosEventConstants.INTEGRATION_STATUS_SUCCESS, "Không tồn tại danh sách hàng hóa");
                return;
            }

            TransCoaDTO tranGI = erpMdModuleService.getTransCoaByCode(companyId, userId, GI_BOM_NVL_TRANS_CODE)
                    .stream()
                    .findFirst()
                    .orElse(null);
            if (tranGI == null)
                throw new BusinessException("Không tìm thấy loại giao dịch xuất kho mã code: " + GI_BOM_NVL_TRANS_CODE);

            TransCoaDTO tranGR = erpMdModuleService.getTransCoaByCode(companyId, userId, GR_BOM_FG_TRANS_CODE)
                    .stream()
                    .findFirst()
                    .orElse(null);
            if (tranGR == null)
                throw new BusinessException("Không tìm thấy loại giao dịch nhập kho mã code: " + GR_BOM_FG_TRANS_CODE);

            TransCoaDTO tranGI_FG = erpMdModuleService.getTransCoaByCode(companyId, userId, GI_BOM_FG_TRANS_CODE)
                    .stream()
                    .findFirst()
                    .orElse(null);
            if (tranGI_FG == null)
                throw new BusinessException("Không tìm thấy loại giao dịch xuất TP BOM mã code: " + GI_BOM_FG_TRANS_CODE);

            Map<Long, ErpAccountDTO> accountDTOMap = erpMdModuleService.getAllAccount(companyId, userId)
                    .stream()
                    .collect(Collectors.toMap(ErpAccountDTO::getId, Function.identity()));

            if (accountDTOMap.isEmpty()) throw new BusinessException("Danh sach tài khoản đang trống!");


            // Load items và goodsType để tìm FB (thành phẩm có BOM)
            Set<Long> allItemIds = details.stream().map(DoDetailsDTO::getItemId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, ItemDTO> itemMap = new HashMap<>(mdCatalog.itemsByIds(context, allItemIds));

            Set<Long> goodsTypeIds = itemMap.values().stream()
                    .map(ItemDTO::getGoodsTypeId).filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, CategoryDetailsDTO> goodsTypeMap = goodsTypeIds.isEmpty() ? Map.of() :
                    mdCatalog.categoriesByTypeAndIds(context, "goods-type", goodsTypeIds);

            List<DoDetailsDTO> fbDetails = details.stream()
                    .filter(d -> {
                        ItemDTO item = itemMap.get(d.getItemId());
                        if (item == null || item.getGoodsTypeId() == null) return false;
                        CategoryDetailsDTO gt = goodsTypeMap.get(item.getGoodsTypeId());
                        return gt != null && PosEventConstants.FB_GOODS_TYPE_CODE.contains(gt.getCode()); // item loại thành phẩm
                    })
                    .collect(Collectors.toList());

            if (fbDetails.isEmpty()) {
                String tp = String.join(", ", PosEventConstants.FB_GOODS_TYPE_CODE);
                publishBomStatus(companyId, billId, PosEventConstants.INTEGRATION_STATUS_ERROR, "Danh sách hàng hóa không có thành phẩm nào! (" + tp + ")");
                return;
            }

            // Tránh tạo trùng phiếu BOM khi retry:
            // mỗi FB item tạo đúng 3 phiếu (B1+B2+B3) → slips kỳ vọng = fbDetails.size() × 3
            // Nếu khớp → đã xử lý đủ, skip. Nếu lệch → có thể tạo dở, throw lỗi để điều tra.
            List<InvHeader> existingBomSlips = invHeaderRepo.findBomSlipsByBillId(companyId, billId,
                    List.of(TransactionType.GI_MATERIAL.getValue(),
                            TransactionType.GR_PROD.getValue(),
                            TransactionType.GI_SEMI.getValue()),
                    ApplicationConstants.STATUS_APPROVED);
            int expectedSlips = fbDetails.size() * 3;
            if (!existingBomSlips.isEmpty()) {
                if (existingBomSlips.size() == expectedSlips) {
                    log.info("---> PosInvService.processBomCreate() ---> Phiếu BOM đã đủ ({}/{}), skip. billId={}", existingBomSlips.size(), expectedSlips, billId);
                    publishBomStatus(companyId, billId, PosEventConstants.INTEGRATION_STATUS_SUCCESS, null);
                    return;
                }
                throw new BusinessException(String.format(
                        "billId=%s có phiếu BOM không hợp lệ: tìm thấy %d phiếu, kỳ vọng %d (%d FB item × 3). Cần kiểm tra dữ liệu thủ công.",
                        billId, existingBomSlips.size(), expectedSlips, fbDetails.size()));
            }

            // Search BOM theo itemCode FB
            List<String> fbItemCodes = fbDetails.stream()
                    .map(d -> itemMap.get(d.getItemId())).filter(Objects::nonNull)
                    .map(ItemDTO::getCode).distinct().collect(Collectors.toList());

            BomSharedSearch search = new BomSharedSearch();
            search.setItemCodes(fbItemCodes);
            List<PosBomSharedDTO> boms = mrpService.searchBom(context, search);
            Map<String, PosBomSharedDTO> bomByItemCode = boms.stream()
                    .collect(Collectors.toMap(PosBomSharedDTO::getItemCode, Function.identity(), (a, b) -> a));

            // Load kho — 1 lần query, build 2 map
            // Gom toàn bộ NVL của bill trước các vòng validate/tạo phiếu; không gọi MD trong mỗi BOM.
            List<PosBomMaterialSharedDTO> allMaterials = boms.stream()
                    .filter(bom -> bom.getMaterials() != null).flatMap(bom -> bom.getMaterials().stream())
                    .filter(material -> "PRIMARY".equals(material.getType())).toList();
            enrichMaterialRefs(context, allMaterials);
            Set<Long> materialIds = allMaterials.stream().map(PosBomMaterialSharedDTO::getMaterialId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            materialIds.removeAll(itemMap.keySet());
            itemMap.putAll(mdCatalog.itemsByIds(context, materialIds));
            Set<Long> allGroupIds = itemMap.values().stream().map(ItemDTO::getGoodsGroupId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, CategoryDetailsDTO> allGoodsGroups =
                    mdCatalog.categoriesByTypeAndIds(context, "goods-group", allGroupIds);
            List<WarehouseDTO> warehouses = mdCatalog.allWarehouses(context);
            Set<Long> allSiteIds = warehouses.stream().map(WarehouseDTO::getSiteId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, SiteDTO> allSites = mdCatalog.sitesByIds(context, allSiteIds);
            Map<String, Long> invOrgMap = warehouses.stream()
                    .collect(Collectors.toMap(WarehouseDTO::getCode, WarehouseDTO::getId, (a, b) -> a));
            Map<Long, WarehouseDTO> warehouseById = warehouses.stream()
                    .collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (a, b) -> a));

            // Validate tất cả trước khi xử lý
            validateBomFlow(companyId, billId, fbDetails, itemMap, bomByItemCode, invOrgMap, warehouseById);

            // Tạo B1 + B2 + B3 cho từng FB item (tất cả trong 1 TX)
            List<Long> allHeaderIds = new ArrayList<>();
            Set<String> postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                    context, "PosInvService.processBomCreate");
            for (DoDetailsDTO fbDetail : fbDetails) {
                ItemDTO fbItem = itemMap.get(fbDetail.getItemId());
                PosBomSharedDTO bom = bomByItemCode.get(fbItem.getCode());
                List<Long> ids = processSingleBomItem(
                        context, doHeaderDTO, fbDetail, fbItem, bom, invOrgMap, warehouseById,
                        itemMap, allGoodsGroups, allSites,
                        tranGI, tranGR, tranGI_FG, accountDTOMap, postableAccountCodes);
                allHeaderIds.addAll(ids);
            }

            // Publish GL sync event — fire AFTER_COMMIT, không ảnh hưởng TX kho
            eventPublisher.publishEvent(new BomGLSyncEvent(
                    this, context, allHeaderIds, postableAccountCodes));
            publishBomStatus(companyId, billId, PosEventConstants.INTEGRATION_STATUS_SUCCESS, null);
            log.info("---> PosInvService.processBomCreate() ---> DONE billId={}", billId);

        } catch (Exception e) {
            log.error("---> PosInvService.processBomCreate() ---> Error billId={}: {}", billId, e.getMessage(), e);
            publishBomStatus(companyId, billId, PosEventConstants.INTEGRATION_STATUS_ERROR, e.getMessage());
            throw e;
        }
    }

    private List<Long> processSingleBomItem(RequestContext context, DoHeaderDTO doHeaderDTO,
                                            DoDetailsDTO fbDetail, ItemDTO fbItem, PosBomSharedDTO bom,
                                            Map<String, Long> invOrgMap, Map<Long, WarehouseDTO> warehouseById,
                                            Map<Long, ItemDTO> allItems, Map<Long, CategoryDetailsDTO> allGoodsGroups,
                                            Map<Long, SiteDTO> allSites, TransCoaDTO tranGI, TransCoaDTO tranGR, TransCoaDTO tranGI_FG,
                                            Map<Long, ErpAccountDTO> accountDTOMap,
                                            Set<String> postableAccountCodes) {
        Long companyId = context.getCompanyId();
        String billId = doHeaderDTO.getBillId();
        String billPrefix = extractBillIdPrefix(billId);

        List<PosBomMaterialSharedDTO> nvlMaterials = bom.getMaterials() == null ? List.of() :
                bom.getMaterials().stream()
                        .filter(m -> "PRIMARY".equals(m.getType()))
                        .collect(Collectors.toList());

        // Kho lấy từ NVL đầu tiên (đã validate tất cả cùng kho)
        String warehouseCode = resolveInvOrgCode(billPrefix, nvlMaterials.get(0).getMaterialCode());
        Long warehouseId = invOrgMap.get(warehouseCode);
        WarehouseDTO warehouse = warehouseById.get(warehouseId);

        // Lookup siteCode từ siteId (cần cho enrichReferences query lot_master)
        String siteCode = Optional.ofNullable(allSites.get(warehouse.getSiteId())).map(SiteDTO::getCode)
                .orElseThrow(() -> new BusinessException("Không tìm thấy site với id=" + warehouse.getSiteId()));

        // Load NVL items
        Set<Long> nvlItemIds = nvlMaterials.stream()
                .filter(m -> m.getMaterialId() != null)
                .map(PosBomMaterialSharedDTO::getMaterialId).collect(Collectors.toSet());
        Map<Long, ItemDTO> nvlItemById = allItems;

        // Giá trung bình NVL — từ ItemSite (cấp site)
        Map<Long, ItemSite> itemSiteByItemId = itemSiteRepo
                .findByCompanyIdAndItemIdInAndSiteIdIn(companyId, nvlItemIds, Set.of(warehouse.getSiteId()))
                .collect(Collectors.toMap(ItemSite::getItemId, Function.identity(), (a, b) -> a));

        // Tồn kho khả dụng NVL — từ ItemWarehouse (cấp warehouse)
        Map<Long, ItemWarehouse> itemWarehouseByItemId = itemWarehouseRepo
                .findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                        companyId, nvlItemIds, Set.of(warehouse.getId()), Set.of(warehouse.getSiteId()))
                .collect(Collectors.toMap(ItemWarehouse::getItemId, Function.identity(), (a, b) -> a));

        // goodsGroup NVL (credit B1)
        Set<Long> nvlGoodsGroupIds = nvlItemById.values().stream()
                .map(ItemDTO::getGoodsGroupId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, CategoryDetailsDTO> nvlGoodsGroupMap = nvlGoodsGroupIds.isEmpty() ? Map.of() :
                allGoodsGroups;

        // goodsGroup TP (debit B2, credit/debit B3)
        if (fbItem.getGoodsGroupId() == null) {
            throw new BusinessException(String.format("Item '%s' chưa cấu hình nhóm hàng hóa (goodsGroup).", fbItem.getCode()));
        }
        List<CategoryDetailsDTO> fbGgList = Optional.ofNullable(allGoodsGroups.get(fbItem.getGoodsGroupId()))
                .map(List::of).orElseGet(List::of);
        if (fbGgList.isEmpty()) {
            throw new BusinessException(String.format("Không tìm thấy nhóm hàng hóa goodsGroupId=%s của item '%s'.", fbItem.getGoodsGroupId(), fbItem.getCode()));
        }
        CategoryDetailsDTO fbGoodsGroup = fbGgList.get(0);
        if (fbGoodsGroup.getInfo() == null || fbGoodsGroup.getInfo().getAccountId() == null) {
            throw new BusinessException(String.format("Nhóm hàng '%s' của item '%s' chưa cấu hình tài khoản kho (accountId).", fbGoodsGroup.getCode(), fbItem.getCode()));
        }

        // Tính actual qty cho từng NVL: min(yêu cầu, tồn kho khả dụng)
        // Case 1: tồn >= YC → xuất đủ; Case 2: 0 < tồn < YC → xuất hết tồn
        // Case 3 (tồn = 0) đã bị chặn ở validateBomFlow
        BigDecimal fbQty = Optional.ofNullable(fbDetail.getQuantity()).orElse(BigDecimal.ONE);
        // actual qty = min(yêu cầu BOM, tồn kho tại kho); averageCost lấy từ ItemSite
        Map<Long, BigDecimal> actualQtyByMaterialId = new HashMap<>();
        BigDecimal totalNvlAmount = BigDecimal.ZERO;
        for (PosBomMaterialSharedDTO mat : nvlMaterials) {
            if (mat.getMaterialId() == null) continue;
            ItemSite site = itemSiteByItemId.get(mat.getMaterialId());
            ItemWarehouse whStock = itemWarehouseByItemId.get(mat.getMaterialId());
            BigDecimal required = fbQty.multiply(mat.getQuantity());
            BigDecimal available = whStock != null && whStock.getAvailable() != null
                    ? whStock.getAvailable() : BigDecimal.ZERO;
            BigDecimal actual = required.min(available); // xuất không vượt tồn kho tại kho
            actualQtyByMaterialId.put(mat.getMaterialId(), actual);
            totalNvlAmount = totalNvlAmount.add(actual.multiply(site.getAverageCost()));
            if (actual.compareTo(required) < 0) {
                log.warn("---> processSingleBomItem ---> NVL materialId={} xuất thiếu: required={}, warehouseAvailable={}, actual={}, billId={}",
                        mat.getMaterialId(), required, available, actual, billId);
            }
        }

        // Lấy tài khoản định khoản từ loại giao dịch
        // tranGI    : accountRefType=1 (Nợ) → B1 debit (154)
        // tranGR    : accountRefType=2 (Có) → B2 credit (154)
        // tranGI_FG : accountRefType=1 (Nợ) → B3 debit (632)
        String giDebitAccount = extractAccountCode(tranGI, 1, accountDTOMap);    // B1 Nợ
        String grCreditAccount = extractAccountCode(tranGR, 2, accountDTOMap);    // B2 Có
        String giFgDebitAccount = extractAccountCode(tranGI_FG, 1, accountDTOMap); // B3 Nợ

        if (giDebitAccount == null)
            throw new BusinessException("Loại giao dịch '" + GI_BOM_NVL_TRANS_CODE + "' chưa cấu hình tài khoản Nợ (accountRefType=1) — dùng cho B1 Xuất NVL.");
        if (grCreditAccount == null)
            throw new BusinessException("Loại giao dịch '" + GR_BOM_FG_TRANS_CODE + "' chưa cấu hình tài khoản Có (accountRefType=2) — dùng cho B2 Nhập TP.");
        if (giFgDebitAccount == null)
            throw new BusinessException("Loại giao dịch '" + GI_BOM_FG_TRANS_CODE + "' chưa cấu hình tài khoản Nợ (accountRefType=1) — dùng cho B3 Xuất TP.");

        // B1: Xuất NVL (GI / IN018 / GI-MATERIAL)
        // Nợ: từ tranGI (accountRefType=1) | Có: goodsGroup NVL (accountId → 132/152/156)
        InvHeaderDTO step1Header = buildBomInvHeader(doHeaderDTO, "BOM-NVL",
                TransactionType.GI_MATERIAL.getValue(), GI_BOM_NVL_TRANS_CODE, PosEventConstants.GI_TRANSACTION);
        TransactionRequest<InvTransactionDTO> b1Req = new TransactionRequest<>();
        b1Req.setPostableAccountCodes(postableAccountCodes);
        b1Req.setTransactions(buildNvlTransactions(companyId, nvlMaterials, nvlItemById, itemSiteByItemId,
                nvlGoodsGroupMap, actualQtyByMaterialId, warehouse, siteCode, giDebitAccount));
        InvHeader step1 = invHeaderService.prepareInvHeaderForPos(context, step1Header, b1Req, TransactionType.GI_MATERIAL.getValue());
        invHeaderService.processCalculationOnlyForPos(
                context, InvHeaderWriter.toDTO(step1, true),
                ApplicationConstants.STATUS_NEW, postableAccountCodes);

        // B2: Nhập TP (GR / IN019 / GR-PROD)
        InvHeaderDTO step2Header = buildBomInvHeader(doHeaderDTO, "BOM-GR",
                TransactionType.GR_PROD.getValue(), GR_BOM_FG_TRANS_CODE, PosEventConstants.GR_TRANSACTION);
        TransactionRequest<InvTransactionDTO> b2Req = new TransactionRequest<>();
        b2Req.setPostableAccountCodes(postableAccountCodes);
        b2Req.setTransactions(List.of(buildFgTransaction(companyId, fbDetail, fbItem, warehouse, siteCode, totalNvlAmount,
                fbGoodsGroup.getInfo().getAccountId(), grCreditAccount)));
        InvHeader step2 = invHeaderService.prepareInvHeaderForPos(context, step2Header, b2Req, TransactionType.GR_PROD.getValue());
        invHeaderService.processCalculationOnlyForPos(
                context, InvHeaderWriter.toDTO(step2, true),
                ApplicationConstants.STATUS_NEW, postableAccountCodes);

        // B3: Xuất TP (GI / IN020 / GI-SEMI)
        InvHeaderDTO step3Header = buildBomInvHeader(doHeaderDTO, "BOM-GI",
                TransactionType.GI_SEMI.getValue(), GI_BOM_FG_TRANS_CODE, PosEventConstants.GI_TRANSACTION);
        TransactionRequest<InvTransactionDTO> b3Req = new TransactionRequest<>();
        b3Req.setPostableAccountCodes(postableAccountCodes);
        b3Req.setTransactions(List.of(buildFgTransaction(companyId, fbDetail, fbItem, warehouse, siteCode, totalNvlAmount,
                giFgDebitAccount, fbGoodsGroup.getInfo().getAccountId())));
        InvHeader step3 = invHeaderService.prepareInvHeaderForPos(context, step3Header, b3Req, TransactionType.GI_SEMI.getValue());
        invHeaderService.processCalculationOnlyForPos(
                context, InvHeaderWriter.toDTO(step3, true),
                ApplicationConstants.STATUS_NEW, postableAccountCodes);

        log.info("---> processSingleBomItem ---> Done B1={}, B2={}, B3={}, itemCode={}, billId={}",
                step1.getId(), step2.getId(), step3.getId(), fbItem.getCode(), billId);

        return List.of(step1.getId(), step2.getId(), step3.getId());

    }

    // ==================== BOM CANCEL ====================

    @Transactional
    public void processBomCancel(Long companyId, String userId, String billId) {
        log.info("---> PosInvService.processBomCancel() ---> billId={}", billId);
        try {
            List<InvHeader> bomSlips = invHeaderRepo.findBomSlipsByBillId(companyId, billId,
                    List.of(TransactionType.GI_MATERIAL.getValue(),
                            TransactionType.GR_PROD.getValue(),
                            TransactionType.GI_SEMI.getValue()),
                    ApplicationConstants.STATUS_APPROVED);

            if (bomSlips.isEmpty()) {
                log.info("---> PosInvService.processBomCancel() ---> Không có phiếu BOM, skip. billId={}", billId);
                publishBomStatus(companyId, billId, PosEventConstants.INTEGRATION_STATUS_CANCELLED, null);
                return;
            }

            // Hủy theo thứ tự B3 → B2 → B1
            Map<String, Integer> cancelOrder = Map.of(
                    TransactionType.GI_SEMI.getValue(), 1,
                    TransactionType.GR_PROD.getValue(), 2,
                    TransactionType.GI_MATERIAL.getValue(), 3);
            bomSlips.sort(Comparator.comparingInt(h -> cancelOrder.getOrDefault(h.getTransType(), 99)));

            RequestContext context = RequestContext.of(companyId, userId);
            for (InvHeader slip : bomSlips) {
                if (!ApplicationConstants.STATUS_APPROVED.equals(slip.getStatus())) {
                    throw new BusinessException(String.format(
                            "Phiếu BOM id=%s (transType=%s) chưa APPROVED — không thể hủy. billId=%s",
                            slip.getId(), slip.getTransType(), billId));
                }
                invHeaderService.createAndApproveCancelDocumentForPos(context, slip);
                log.info("---> processBomCancel ---> Đã hủy phiếu id={}, transType={}", slip.getId(), slip.getTransType());
            }

            publishBomStatus(companyId, billId, PosEventConstants.INTEGRATION_STATUS_CANCELLED, null);

        } catch (Exception e) {
            log.error("---> PosInvService.processBomCancel() ---> Error billId={}: {}", billId, e.getMessage(), e);
            publishBomStatus(companyId, billId, PosEventConstants.INTEGRATION_STATUS_ERROR, e.getMessage());
            throw e;
        }
    }

    // ==================== BOM Validate ====================

    private void validateBomFlow(Long companyId, String billId, List<DoDetailsDTO> fbDetails,
                                 Map<Long, ItemDTO> itemMap, Map<String, PosBomSharedDTO> bomByItemCode,
                                 Map<String, Long> invOrgMap, Map<Long, WarehouseDTO> warehouseById) {
        StringBuilder errors = new StringBuilder();
        String billPrefix = extractBillIdPrefix(billId);

        for (DoDetailsDTO detail : fbDetails) {
            ItemDTO fbItem = itemMap.get(detail.getItemId());
            String itemCode = fbItem != null ? fbItem.getCode() : "id=" + detail.getItemId();

            PosBomSharedDTO bom = bomByItemCode.get(itemCode);
            if (bom == null) {
                errors.append(String.format("[Item %s] Chưa được cấu hình BOM.%n", itemCode));
                continue;
            }

            List<PosBomMaterialSharedDTO> primaryMaterials = bom.getMaterials() == null ? List.of() :
                    bom.getMaterials().stream()
                            .filter(m -> "PRIMARY".equals(m.getType())).collect(Collectors.toList());

            if (primaryMaterials.isEmpty()) {
                errors.append(String.format("[Item %s] BOM '%s' không có NVL PRIMARY nào.%n", itemCode, bom.getBomCode()));
                continue;
            }

            // Bổ sung materialCode/materialId còn thiếu từ DB trước khi validate
            // Tham chiếu NVL đã được nạp MD theo lô cho cả bill trước khi vào vòng này.

            // Check BTP (Không hỗ trợ bom data cấp) và các trường bắt buộc của NVL
            for (PosBomMaterialSharedDTO mat : primaryMaterials) {
                if (mat.getMaterialCode() == null && mat.getMaterialId() == null) {
                    errors.append(String.format("[Item %s] Có NVL trong BOM '%s' thiếu cả materialCode lẫn materialId — không thể xác định.%n", itemCode, bom.getBomCode()));
                    continue;
                }
                if (mat.getRefBomId() != null) {
                    errors.append(String.format("[Item %s] NVL '%s' là BTP (refBomId=%s) — không hỗ trợ BOM đa cấp.%n",
                            itemCode, mat.getMaterialCode(), mat.getRefBomId()));
                }
            }

            // Validate kho NVL — phải cùng 1 kho
            String firstWCode = null;
            Long firstWarehouseId = null;
            boolean warehouseOk = true;
            Set<Long> validNvlItemIds = new HashSet<>();
            Long validSiteId = null;

            for (PosBomMaterialSharedDTO mat : primaryMaterials) {
                String wCode = resolveInvOrgCode(billPrefix, mat.getMaterialCode());
                if (wCode.isEmpty()) {
                    errors.append(String.format("[Item %s] Không xác định được kho cho NVL '%s'.%n", itemCode, mat.getMaterialCode()));
                    warehouseOk = false;
                    continue;
                }
                Long wId = invOrgMap.get(wCode);
                if (wId == null) {
                    errors.append(String.format("[Item %s] Kho '%s' của NVL '%s' không tồn tại trong hệ thống.%n", itemCode, wCode, mat.getMaterialCode()));
                    warehouseOk = false;
                    continue;
                }
                if (firstWCode == null) {
                    firstWCode = wCode;
                    firstWarehouseId = wId;
                    WarehouseDTO wh = warehouseById.get(wId);
                    validSiteId = wh != null ? wh.getSiteId() : null;
                } else if (!firstWCode.equals(wCode)) {
                    errors.append(String.format("[Item %s] NVL '%s' thuộc kho '%s' khác kho đầu '%s' — NVL phải cùng kho.%n",
                            itemCode, mat.getMaterialCode(), wCode, firstWCode));
                    warehouseOk = false;
                }
                if (mat.getMaterialId() != null) validNvlItemIds.add(mat.getMaterialId());
            }

            // Validate averageCost (từ ItemSite theo siteId) và tồn kho (từ ItemWarehouse theo warehouseId)
            if (warehouseOk && firstWarehouseId != null && validSiteId != null && !validNvlItemIds.isEmpty()) {
                // Giá trung bình — cấp site
                Map<Long, ItemSite> siteByItemId = itemSiteRepo
                        .findByCompanyIdAndItemIdInAndSiteIdIn(companyId, validNvlItemIds, Set.of(validSiteId))
                        .collect(Collectors.toMap(ItemSite::getItemId, Function.identity(), (a, b) -> a));

                // Tồn kho khả dụng — cấp warehouse
                Map<Long, ItemWarehouse> warehouseStockByItemId = itemWarehouseRepo
                        .findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                                companyId, validNvlItemIds, Set.of(firstWarehouseId), Set.of(validSiteId))
                        .collect(Collectors.toMap(ItemWarehouse::getItemId, Function.identity(), (a, b) -> a));

                // Base unit của NVL — để kiểm tra đơn vị tính đồng nhất với ItemSite
                Map<Long, ItemDTO> nvlItemById = itemMap;

                for (PosBomMaterialSharedDTO mat : primaryMaterials) {
                    if (mat.getMaterialId() == null) continue;

                    ItemSite site = siteByItemId.get(mat.getMaterialId());
                    if (site == null || site.getAverageCost() == null
                            || site.getAverageCost().compareTo(BigDecimal.ZERO) <= 0) {
                        errors.append(String.format("[Item %s] NVL '%s' chưa có giá trung bình (averageCost > 0) tại site kho '%s'.%n",
                                itemCode, mat.getMaterialCode(), firstWCode));
                    }

                    // Tồn kho = 0 tại kho → không thể xuất, pending cả luồng
                    ItemWarehouse whStock = warehouseStockByItemId.get(mat.getMaterialId());
                    BigDecimal available = whStock != null ? whStock.getAvailable() : null;
                    if (available == null || available.compareTo(BigDecimal.ZERO) <= 0) {
                        errors.append(String.format("[Item %s] NVL '%s' tồn kho = 0 tại kho '%s' — không thể xuất kho.%n",
                                itemCode, mat.getMaterialCode(), firstWCode));
                    }

                    // Validate đơn vị tính: BOM dùng đơn vị cơ bản của NVL; giá trung bình ItemSite phải cùng đơn vị
                    // PosBomMaterialSharedDTO không chứa trường unit → kiểm tra gián tiếp qua Item.unit vs ItemSite.unit
                    if (site != null) {
                        ItemDTO nvlItem = nvlItemById.get(mat.getMaterialId());
                        String itemBaseUnit = nvlItem != null ? nvlItem.getUnit() : null;
                        if (itemBaseUnit != null && site.getUnit() != null
                                && !itemBaseUnit.equals(site.getUnit())) {
                            errors.append(String.format(
                                    "[Item %s] NVL '%s' đơn vị tính kho (ItemSite.unit='%s') khác đơn vị cơ bản hàng hóa (Item.unit='%s'). " +
                                            "Cần cấu hình lại giá trung bình kho theo đúng đơn vị cơ bản.%n",
                                    itemCode, mat.getMaterialCode(), site.getUnit(), itemBaseUnit));
                        }
                    }
                }
            }
        }

        if (!errors.isEmpty()) {
            throw new BusinessException("billId=" + billId + " — lỗi luồng BOM:\n" + errors.toString().stripTrailing());
        }
    }

    // ==================== BOM Helpers ====================

    private void publishBomStatus(Long companyId, String billId, String status, String errorMessage) {
        eventPublisher.publishEvent(new PosStatusEvent(this, companyId, billId, DoField.BOM, status, errorMessage));
    }

    private InvHeaderDTO buildBomInvHeader(DoHeaderDTO doHeaderDTO, String codePrefix,
                                           String transType, String transCode, String transaction) {
        String random = UUID.randomUUID().toString().replace("-", "").substring(0, 4).toUpperCase();
        InvHeaderDTO dto = new InvHeaderDTO();
        dto.setTransType(transType);
        dto.setTransaction(transaction);
        dto.setTransCode(transCode);
        dto.setTransDate(doHeaderDTO.getDeliDate() != null ? doHeaderDTO.getDeliDate().toInstant() : null);
        dto.setDocumentDate(doHeaderDTO.getDeliDate() != null ? doHeaderDTO.getDeliDate().toInstant() : null);
        dto.setCurrency("VND");
        dto.setCode(codePrefix + "-" + random + "-" + doHeaderDTO.getBillId());
        dto.setBillId(doHeaderDTO.getBillId());
        dto.setInvoiceNo(doHeaderDTO.getBillId());
        dto.setDescription(doHeaderDTO.getBillId());
        dto.setApplication(PosEventConstants.POS_APPLICATION);
        dto.setStatus(ApplicationConstants.STATUS_APPROVED);
        return dto;
    }

    private List<InvTransactionDTO> buildNvlTransactions(Long companyId,
                                                         List<PosBomMaterialSharedDTO> nvlMaterials,
                                                         Map<Long, ItemDTO> nvlItemById,
                                                         Map<Long, ItemSite> itemSiteByItemId,
                                                         Map<Long, CategoryDetailsDTO> nvlGoodsGroupMap,
                                                         Map<Long, BigDecimal> actualQtyByMaterialId,
                                                         WarehouseDTO warehouse,
                                                         String siteCode,
                                                         String giDebitAccount) {
        return nvlMaterials.stream()
                .filter(m -> m.getMaterialId() != null)
                .map(m -> {
                    ItemDTO nvlItem = nvlItemById.get(m.getMaterialId());
                    ItemSite site = itemSiteByItemId.get(m.getMaterialId());
                    BigDecimal nvlQty = actualQtyByMaterialId.getOrDefault(m.getMaterialId(), BigDecimal.ZERO);
                    BigDecimal cost = site.getAverageCost();

                    InvTransactionDTO tx = new InvTransactionDTO();
                    tx.setCompanyId(companyId);
                    tx.setId(SnowflakeId.getInstance().nextId());
                    if (nvlItem != null) {
                        tx.setItemId(nvlItem.getId());
                        tx.setItemCode(nvlItem.getCode());
                        tx.setPricingMethod(nvlItem.getPricingMethod());
                    }
                    tx.setQuantity(nvlQty);
                    tx.setWarehouseId(warehouse.getId());
                    tx.setSiteId(warehouse.getSiteId());
                    tx.setSiteCode(siteCode);
                    tx.setWarehouseCode(warehouse.getCode());
                    tx.setLocationCode(null);
                    tx.setUnit(site.getUnit());
                    tx.setUnitCost(cost);
                    tx.setTotalAmount(nvlQty.multiply(cost));
                    // B1: Nợ từ tranGI (accountRefType=1 → 154) / Có TK kho NVL (goodsGroup → 132/152/156)
                    tx.setDebit(giDebitAccount);
                    CategoryDetailsDTO gg = nvlItem != null ? nvlGoodsGroupMap.get(nvlItem.getGoodsGroupId()) : null;
                    tx.setCredit(gg != null && gg.getInfo() != null ? gg.getInfo().getAccountId() : null);
                    return tx;
                })
                .collect(Collectors.toList());
    }

    private InvTransactionDTO buildFgTransaction(Long companyId, DoDetailsDTO fbDetail, ItemDTO fbItem,
                                                 WarehouseDTO warehouse, String siteCode, BigDecimal totalAmount,
                                                 String debit, String credit) {
        BigDecimal qty = Optional.ofNullable(fbDetail.getQuantity()).orElse(BigDecimal.ONE);
        BigDecimal unitCost = qty.compareTo(BigDecimal.ZERO) != 0
                ? totalAmount.divide(qty, 6, java.math.RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        InvTransactionDTO tx = new InvTransactionDTO();
        tx.setCompanyId(companyId);
        tx.setId(SnowflakeId.getInstance().nextId());
        tx.setItemId(fbItem.getId());
        tx.setItemCode(fbItem.getCode());
        tx.setPricingMethod(fbItem.getPricingMethod());
        tx.setQuantity(qty);
        tx.setWarehouseId(warehouse.getId());
        tx.setSiteId(warehouse.getSiteId());
        tx.setSiteCode(siteCode);
        tx.setWarehouseCode(warehouse.getCode());
        tx.setLocationCode(null);
        tx.setUnit(fbDetail.getConvertUnitCode());
        tx.setUnitCost(unitCost);
        tx.setTotalAmount(totalAmount);
        tx.setDebit(debit);
        tx.setCredit(credit);
        return tx;
    }

    /**
     * Bổ sung materialCode/materialId còn thiếu trong BOM materials.
     * - Có materialId, thiếu materialCode → batch load theo id
     * - Có materialCode, thiếu materialId → lookup đơn lẻ theo code
     * - Thiếu cả hai → giữ nguyên (sẽ bị chặn ở validate)
     */
    /**
     * Lấy mã tài khoản (accountCode) từ TransCoaDTO theo loại:
     * accountRefType = 1 → Nợ (Debit)
     * accountRefType = 2 → Có (Credit)
     */
    private String extractAccountCode(TransCoaDTO transCoa, int accountRefType,
                                      Map<Long, ErpAccountDTO> accountDTOMap) {
        if (transCoa == null || transCoa.getItems() == null) return null;
        return transCoa.getItems().stream()
                .filter(i -> Objects.equals(i.getAccountRefType(), accountRefType))
                .map(AccountRefDTO::getRefAccountId)
                .filter(Objects::nonNull)
                .map(refId -> {
                    ErpAccountDTO account = accountDTOMap.get(refId);
                    return account != null ? account.getAccountCode() : null;
                })
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private void enrichMaterialRefs(RequestContext context, List<PosBomMaterialSharedDTO> materials) {
        // Batch fill materialCode từ materialId
        Set<Long> missingCodeIds = materials.stream()
                .filter(m -> m.getMaterialId() != null && (m.getMaterialCode() == null || m.getMaterialCode().isBlank()))
                .map(PosBomMaterialSharedDTO::getMaterialId)
                .collect(Collectors.toSet());
        if (!missingCodeIds.isEmpty()) {
            Map<Long, ItemDTO> byId = mdCatalog.itemsByIds(context, missingCodeIds);
            materials.stream()
                    .filter(m -> m.getMaterialId() != null && (m.getMaterialCode() == null || m.getMaterialCode().isBlank()))
                    .forEach(m -> {
                        ItemDTO item = byId.get(m.getMaterialId());
                        if (item != null) m.setMaterialCode(item.getCode());
                    });
        }

        // Batch fill materialId từ materialCode — 1 lần query
        Set<String> missingIdCodes = materials.stream()
                .filter(m -> m.getMaterialId() == null && m.getMaterialCode() != null && !m.getMaterialCode().isBlank())
                .map(PosBomMaterialSharedDTO::getMaterialCode)
                .collect(Collectors.toSet());
        if (!missingIdCodes.isEmpty()) {
            Map<String, ItemDTO> byCode = mdCatalog.itemsByCodes(context, missingIdCodes);
            materials.stream()
                    .filter(m -> m.getMaterialId() == null && m.getMaterialCode() != null && !m.getMaterialCode().isBlank())
                    .forEach(m -> {
                        ItemDTO item = byCode.get(m.getMaterialCode());
                        if (item != null) m.setMaterialId(item.getId());
                    });
        }
    }

    private String extractBillIdPrefix(String billId) {
        if (billId == null) return "";
        int dash = billId.indexOf("-");
        return dash > 0 ? billId.substring(0, dash) : "";
    }

    private String resolveInvOrgCode(String billPrefix, String materialCode) {
        if (materialCode == null) return "";
        String mc = materialCode.toUpperCase();
        if (PosEventConstants.MELLOW_SIX.equals(billPrefix)) {
            if (mc.startsWith("F")) return "MLBEP0101";
            if (mc.startsWith("B")) return "MLBAR0101";
        } else if (PosEventConstants.GIZA_CODE.equals(billPrefix)) {
            if (mc.startsWith("B")) return "GZSAK0101";
            if (mc.startsWith("F")) return "GZSUS0101";
        }
        return "";
    }
}
