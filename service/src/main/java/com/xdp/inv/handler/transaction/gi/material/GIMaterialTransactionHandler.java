package com.xdp.inv.handler.transaction.gi.material;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.handler.transaction.gi.BaseGITransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.utils.ProductionInventoryUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.mrp.sdk.api.SharedPrdMatIssueAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReq;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqLineDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Tạm ngừng đăng ký bean; GI-MATERIAL đi qua GI thường, giữ class để phát triển tiếp. */
@RequiredArgsConstructor
public class GIMaterialTransactionHandler extends BaseGITransactionHandler {

    private final InvTransactionRepo invTransactionRepo;
    private final SharedPrdMatIssueAPI prdMatIssueAPI;
    private final DataSource dataSource;

    @Override
    public List<String> getTypes() {
        return List.of(ApplicationConstants.TransactionType.GI_MATERIAL.getValue());
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GIMaterialTransactionBusiness(this);
    }

    @Override
    protected void validateBeforeCommit(
            RequestContext context,
            Connection connection,
            InvHeader invHeader,
            RefTransactionResponse refResponse,
            Set<Long> deleteIds
    ) throws Exception {
        Map<Long, MaterialLine> finalLines = loadCurrentLines(context, invHeader.getId());
        safeDeleteIds(deleteIds).forEach(finalLines::remove);
        for (InvTransactionDTO transaction : refResponse.getInvTransactionDTOMap().values()) {
            if (transaction != null && transaction.getId() != null) {
                finalLines.put(transaction.getId(), MaterialLine.from(transaction));
            }
        }
        validateLines(context, connection, invHeader, finalLines.values());
    }

    /** Tái kiểm tra phiếu đã lưu khi gửi duyệt và ngay trước ghi sổ. */
    public void validatePersisted(RequestContext context, InvHeader header) {
        Map<Long, MaterialLine> lines = loadCurrentLines(context, header.getId());
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            validateLines(context, connection, header, lines.values());
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Cannot validate GI-MATERIAL production order availability", exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void validateLines(
            RequestContext context,
            Connection connection,
            InvHeader header,
            Iterable<MaterialLine> lines
    ) throws Exception {
        List<MaterialLine> finalLines = new java.util.ArrayList<>();
        lines.forEach(finalLines::add);
        if (finalLines.isEmpty()) {
            return;
        }
        validateRequiredReferences(finalLines);

        LinkedHashSet<Long> orderIds = finalLines.stream()
                .map(MaterialLine::prdOrdId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        lockProductionOrders(connection, context.getCompanyId(), orderIds);

        List<PrdOrdMatReqDTO> requirements = prdMatIssueAPI.calculateMatReqs(
                context,
                PrdOrdMatReq.builder()
                        .productionOrderIds(List.copyOf(orderIds))
                        .excludeInventoryHeaderId(header.getId())
                        .build()
        );
        Map<Long, PrdOrdMatReqDTO> requirementByOrder = safe(requirements).stream()
                .collect(Collectors.toMap(
                        PrdOrdMatReqDTO::getProductionOrderId,
                        Function.identity(),
                        (left, ignored) -> left,
                        LinkedHashMap::new
                ));
        if (!requirementByOrder.keySet().containsAll(orderIds)) {
            Set<Long> missingOrderIds = orderIds.stream()
                    .filter(orderId -> !requirementByOrder.containsKey(orderId))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.gi_material_validate_invalid_production_order,
                    missingOrderIds, "-");
        }

        validateProductionSites(finalLines, requirementByOrder);

        Map<MaterialKey, BigDecimal> requestedByMaterial = finalLines.stream()
                .collect(Collectors.groupingBy(
                        line -> new MaterialKey(line.prdOrdId(), line.itemId()),
                        LinkedHashMap::new,
                        Collectors.reducing(
                                BigDecimal.ZERO, MaterialLine::baseQuantity, BigDecimal::add)
                ));
        for (Map.Entry<MaterialKey, BigDecimal> entry : requestedByMaterial.entrySet()) {
            MaterialKey key = entry.getKey();
            PrdOrdMatReqDTO order = requirementByOrder.get(key.prdOrdId());
            boolean codeMatches = finalLines.stream()
                    .filter(line -> Objects.equals(line.prdOrdId(), key.prdOrdId()))
                    .allMatch(line -> Objects.equals(
                            order.getProductionOrderCode(), line.prdOrdCode()));
            if (!codeMatches) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gi_material_validate_invalid_production_order,
                        key.prdOrdId(), finalLines.stream()
                                .filter(line -> Objects.equals(line.prdOrdId(), key.prdOrdId()))
                                .map(MaterialLine::prdOrdCode)
                                .findFirst().orElse("-"));
            }

            List<PrdOrdMatReqLineDTO> materials = safe(order.getMaterials()).stream()
                    .filter(line -> Objects.equals(line.getMaterialId(), key.itemId()))
                    .toList();
            if (materials.isEmpty()) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gi_material_validate_item_not_in_bom,
                        order.getProductionOrderCode(), key.itemId());
            }
            // Neu cung item xuat o nhieu cong doan/nhom, cong theo tung group,
            // khong cong lap lai cung mot group thay the.
            BigDecimal available = materials.stream()
                    .collect(Collectors.toMap(
                            line -> line.getMaterialGroupId() == null
                                    ? line.getBomMaterialId() : line.getMaterialGroupId(),
                            this::available,
                            BigDecimal::add,
                            LinkedHashMap::new))
                    .values().stream()
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (entry.getValue().compareTo(available.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gi_material_validate_exceed_available,
                        order.getProductionOrderCode(), key.itemId(), available);
            }
        }
    }

    /** Doi chieu nha may tren dong kho voi nha may cua BOM da dong bang tren MRP. */
    private void validateProductionSites(
            List<MaterialLine> lines,
            Map<Long, PrdOrdMatReqDTO> requirementByOrder
    ) {
        for (MaterialLine line : lines) {
            PrdOrdMatReqDTO order = requirementByOrder.get(line.prdOrdId());
            if (order == null) {
                continue;
            }
            if (order.getProductionSiteId() == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gi_material_validate_production_site_required,
                        order.getProductionOrderCode(), order.getBomId(), order.getBomVersionId());
            }
            if (!Objects.equals(order.getProductionSiteId(), line.siteId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gi_material_validate_production_site_mismatch,
                        order.getProductionOrderCode(), order.getProductionSiteId(),
                        line.itemCode() == null ? line.itemId() : line.itemCode(),
                        line.siteCode() == null ? line.siteId() : line.siteCode());
            }
        }
    }

    private Map<Long, MaterialLine> loadCurrentLines(RequestContext context, Long headerId) {
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(
                context.getCompanyId(), headerId)) {
            return stream.collect(Collectors.toMap(
                    InvTransaction::getId,
                    MaterialLine::from,
                    (left, ignored) -> left,
                    LinkedHashMap::new
            ));
        }
    }

    private void validateRequiredReferences(Iterable<MaterialLine> lines) {
        for (MaterialLine line : lines) {
            if (line.prdOrdId() == null || !StringUtils.hasText(line.prdOrdCode())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gi_material_validate_required_production_order);
            }
            if (line.itemId() == null || line.baseQuantity() == null
                    || line.baseQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
            }
        }
    }

    private void lockProductionOrders(Connection connection, Long companyId, Set<Long> orderIds)
            throws Exception {
        List<Long> sortedIds = orderIds.stream().sorted(Comparator.naturalOrder()).toList();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT pg_advisory_xact_lock(?)")) {
            for (Long orderId : sortedIds) {
                statement.setLong(1, ProductionInventoryUtils.productionOrderLockKey(companyId, orderId));
                statement.execute();
            }
        }
    }

    /**
     * Tao cung khoa BIGINT ma GR-MATERIAL su dung cho mot lenh san xuat.
     *
     * <p>companyId tach mien du lieu giua cac cong ty. Hang so nhan va cac buoc
     * xor/shift giup phan tan cac ID gan nhau tren mien long. Day khong phai ma
     * hoa; muc dich la tao mot khoa on dinh, co xac suat va cham rat thap.</p>
     *
     * <p>pg_advisory_xact_lock tu dong nha khoa khi transaction ket thuc.</p>
     */
    private BigDecimal available(PrdOrdMatReqLineDTO material) {
        if (material.getAvailableQuantity() != null) {
            return material.getAvailableQuantity().max(BigDecimal.ZERO);
        }
        return quantity(material.getRequiredQuantity())
                .subtract(quantity(material.getReservedQuantity()))
                .subtract(quantity(material.getIssuedQuantity()))
                .max(BigDecimal.ZERO);
    }

    private BigDecimal quantity(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private Set<Long> safeDeleteIds(Set<Long> deleteIds) {
        return deleteIds == null ? Set.of() : deleteIds.stream()
                .filter(Objects::nonNull)
                .filter(id -> id > 0)
                .collect(Collectors.toSet());
    }

    private <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }

    private record MaterialKey(Long prdOrdId, Long itemId) {
    }

    private record MaterialLine(
            Long prdOrdId,
            String prdOrdCode,
            Long itemId,
            String itemCode,
            Long siteId,
            String siteCode,
            BigDecimal baseQuantity
    ) {
        static MaterialLine from(InvTransaction entity) {
            return new MaterialLine(
                    entity.getPrdOrdId(), entity.getPrdOrdCode(), entity.getItemId(),
                    null, entity.getSiteId(), null,
                    entity.getBaseQuantity() == null
                            ? entity.getQuantity() : entity.getBaseQuantity());
        }

        static MaterialLine from(InvTransactionDTO dto) {
            return new MaterialLine(
                    dto.getPrdOrdId(), dto.getPrdOrdCode(), dto.getItemId(),
                    dto.getItemCode(), dto.getSiteId(), dto.getSiteCode(),
                    dto.getBaseQuantity() == null ? dto.getQuantity() : dto.getBaseQuantity());
        }
    }
}
