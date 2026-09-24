package com.xdp.inv.handler.transaction.gr.material;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.mrp.sdk.api.SharedPrdMatIssueAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReq;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdMatReqLineDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.PrdMatCommitmentDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Handler rieng cho nghiep vu GR-MATERIAL.
 *
 * <p>Handler ghep trang thai cu trong database voi du lieu dang sua, khoa theo
 * lenh san xuat va chan nhap tra vuot so luong vat tu da xuat con lai.</p>
 */
@Component
@RequiredArgsConstructor
public class GRMaterialTransactionHandler extends BaseGRTransactionHandler {

    private final InvTransactionRepo invTransactionRepo;
    private final SharedPrdMatIssueAPI prdMatIssueAPI;
    private final DataSource dataSource;

    @Override
    public List<String> getTypes() {
        return List.of(ApplicationConstants.TransactionType.GR_MATERIAL.getValue());
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GRMaterialTransactionBusiness(this);
    }

    @Override
    protected void validateBeforeCommit(RequestContext context, Connection connection, InvHeader header,
                                        RefTransactionResponse response, Set<Long> deleteIds) throws Exception {
        Map<Long, Line> lines = new LinkedHashMap<>();
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(
                context.getCompanyId(), header.getId())) {
            stream.forEach(t -> lines.put(t.getId(), Line.from(t)));
        }
        if (deleteIds != null) {
            deleteIds.forEach(lines::remove);
        }
        response.getInvTransactionDTOMap().values().forEach(transaction -> {
            if (transaction != null) {
                lines.put(transaction.getId(), Line.from(transaction));
            }
        });
        if (lines.isEmpty()) {
            return;
        }
        lines.values().forEach(this::validateLine);
        Set<Long> orderIds = lines.values().stream()
                .map(Line::orderId)
                .collect(Collectors.toCollection(TreeSet::new));
        lock(connection, context.getCompanyId(), orderIds);
        // MRP xac nhan order va danh sach vat tu theo BOM.
        List<PrdOrdMatReqDTO> requirements = prdMatIssueAPI.calculateMatReqs(
                context,
                PrdOrdMatReq.builder()
                        .productionOrderIds(new ArrayList<>(orderIds))
                        .excludeInventoryHeaderId(header.getId())
                        .build());
        Map<Long, PrdOrdMatReqDTO> byOrder = Optional.ofNullable(requirements)
                .orElse(List.of())
                .stream()
                .collect(Collectors.toMap(
                        PrdOrdMatReqDTO::getProductionOrderId,
                        Function.identity()));
        List<PrdMatCommitmentDTO> commitments = invTransactionRepo.sumProductionMaterialCommitments(
                context.getCompanyId(), orderIds, header.getId());
        Map<Key, PrdMatCommitmentDTO> byKey = Optional.ofNullable(commitments)
                .orElse(List.of())
                .stream()
                .collect(Collectors.toMap(
                        commitment -> new Key(commitment.getPrdOrdId(), commitment.getItemId()),
                        Function.identity(),
                        (left, ignored) -> left));
        Map<Key, BigDecimal> requested = lines.values().stream()
                .collect(Collectors.groupingBy(
                        line -> new Key(line.orderId(), line.itemId()),
                        Collectors.reducing(BigDecimal.ZERO, Line::quantity, BigDecimal::add)));
        for (Map.Entry<Key, BigDecimal> entry : requested.entrySet()) {
            Key key = entry.getKey();
            PrdOrdMatReqDTO order = byOrder.get(key.orderId());
            String orderCode = lines.values().stream()
                    .filter(line -> line.orderId().equals(key.orderId()))
                    .map(Line::orderCode)
                    .findFirst()
                    .orElse(null);
            if (order == null || !Objects.equals(order.getProductionOrderCode(), orderCode)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gi_material_validate_invalid_production_order,
                        key.orderId(), orderCode);
            }
            validateProductionSites(lines.values(), order);
            PrdOrdMatReqLineDTO material = Optional.ofNullable(order.getMaterials())
                    .orElse(List.of())
                    .stream()
                    .filter(item -> Objects.equals(item.getMaterialId(), key.itemId()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ApplicationConstants.ValidationCode.gi_material_validate_item_not_in_bom,
                            order.getProductionOrderCode(), key.itemId()));
            PrdMatCommitmentDTO commitment = byKey.get(key);
            BigDecimal issued = nonNegative(commitment == null ? null : commitment.getIssuedQuantity());
            BigDecimal returned = nonNegative(commitment == null ? null : commitment.getReturnedQuantity());
            BigDecimal reserved = nonNegative(commitment == null ? null : commitment.getReturnReservedQuantity());
            BigDecimal available = issued.subtract(returned).subtract(reserved).max(BigDecimal.ZERO);
            if (entry.getValue().compareTo(available.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gi_material_validate_exceed_available,
                        order.getProductionOrderCode(), material.getMaterialCode(), available);
            }
        }
    }

    // Doi chieu nha may cua dong nhap tra voi nha may san xuat tren MRP.
    private void validateProductionSites(Collection<Line> lines, PrdOrdMatReqDTO order) {
        if (order.getProductionSiteId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.gi_material_validate_production_site_required,
                    order.getProductionOrderCode(), order.getBomId(), order.getBomVersionId());
        }
        lines.stream()
                .filter(line -> Objects.equals(line.orderId(), order.getProductionOrderId()))
                .filter(line -> !Objects.equals(line.siteId(), order.getProductionSiteId()))
                .findFirst()
                .ifPresent(line -> {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.gi_material_validate_production_site_mismatch,
                            order.getProductionOrderCode(), order.getProductionSiteId(),
                            line.itemCode() == null ? line.itemId() : line.itemCode(),
                            line.siteCode() == null ? line.siteId() : line.siteCode());
                });
    }

    // Doi soat lai phieu da luu khi gui duyet va ngay truoc khi ghi so.
    public void validatePersisted(RequestContext context, InvHeader header) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            validateBeforeCommit(context, connection, header, new RefTransactionResponse(), Set.of());
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot validate GR-MATERIAL return availability", exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    // Kiem tra thong tin bat buoc cua tung dong nhap tra.
    private void validateLine(Line line) {
        if (line.orderId() == null
                || !StringUtils.hasText(line.orderCode())
                || line.itemId() == null
                || line.quantity() == null
                || line.quantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.gi_material_validate_required_production_order);
        }
    }

    private BigDecimal nonNegative(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.max(BigDecimal.ZERO);
    }

    // Khoa theo order de tranh hai phieu cung vuot so luong dong thoi.
    private void lock(Connection connection, Long companyId, Set<Long> orderIds) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT pg_advisory_xact_lock(?)")) {
            for (Long orderId : orderIds) {
                statement.setLong(1, ProductionOrderLockKey.create(companyId, orderId));
                statement.execute();
            }
        }
    }

    private record Key(Long orderId, Long itemId) {
    }
    private record Line(
            Long orderId,
            String orderCode,
            Long itemId,
            String itemCode,
            Long siteId,
            String siteCode,
            BigDecimal quantity
    ) {
        static Line from(InvTransaction transaction) {
            return new Line(
                    transaction.getPrdOrdId(), transaction.getPrdOrdCode(), transaction.getItemId(),
                    null, transaction.getSiteId(), null,
                    transaction.getBaseQuantity() == null
                            ? transaction.getQuantity() : transaction.getBaseQuantity());
        }

        static Line from(InvTransactionDTO transaction) {
            return new Line(
                    transaction.getPrdOrdId(), transaction.getPrdOrdCode(), transaction.getItemId(),
                    transaction.getItemCode(), transaction.getSiteId(), transaction.getSiteCode(),
                    transaction.getBaseQuantity() == null
                            ? transaction.getQuantity() : transaction.getBaseQuantity());
        }
    }
    /**
     * Tao khoa BIGINT on dinh cho PostgreSQL advisory transaction lock.
     *
     * <p>Khoa duoc tao tu companyId va productionOrderId de hai cong ty co cung
     * ID lenh san xuat khong khoa lan nhau. Cung mot cap dau vao luon tao cung
     * mot gia tri khoa, nhung cac cap khac nhau duoc phan tan tren mien long.</p>
     *
     * <p>Cong thuc nay phai giong GI-MATERIAL. Nho vay thao tac xuat va nhap tra
     * tren cung lenh san xuat se xep hang tren cung mot khoa, tranh ca hai phieu
     * doc cung mot so du va cung commit vuot gioi han.</p>
     *
     * <p>pg_advisory_xact_lock giu khoa den khi transaction commit hoac rollback;
     * ung dung khong can va khong duoc tu mo khoa thu cong.</p>
     */
    static final class ProductionOrderLockKey {

        private ProductionOrderLockKey() {
        }

        static long create(Long companyId, Long productionOrderId) {
            long value = (companyId == null ? 0L : companyId) * 0x9E3779B97F4A7C15L
                    + (productionOrderId == null ? 0L : productionOrderId);
            value ^= value >>> 33;
            value *= 0xff51afd7ed558ccdL;
            value ^= value >>> 33;
            return value;
        }
    }
}
