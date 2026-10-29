package com.xdp.inv.handler.transaction.gr.product;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.BusinessHandler;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.utils.ProductionInventoryUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.mrp.sdk.api.SharedPrdProdReceiptAPI;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdReceiptDTO;
import com.xdp.mrp.sdk.dto.inventory.PrdOrdReceiptReq;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Handler rieng cho GR-PROD nhap thanh pham/BTP tu lenh san xuat.
 *
 * <p>Moi dong phai map chinh xac LSX va nha may. Dong thanh pham cua LSX doi soat them don vi va chan tong nhap vuot
 * so con lai; dong ma hang khac (phe pham tu phieu xac nhan san xuat) chi kiem LSX va nha may. Handler khoa LSX va ghep
 * du lieu cu voi payload dang sua.</p>
 *
 * <p>Tạm ngừng đăng ký Spring bean: GR-PROD dùng GRTransactionHandler theo yêu cầu
 * ngày 27/10/2026. Giữ implementation để phát triển lại contract sản xuất sau.</p>
 */
@RequiredArgsConstructor
public class GRProdTransactionHandler extends BaseGRTransactionHandler {

    private final InvTransactionRepo invTransactionRepo;
    private final SharedPrdProdReceiptAPI receiptAPI;
    private final DataSource dataSource;

    @Override
    public List<String> getTypes() {
        return List.of(ApplicationConstants.TransactionType.GR_PROD.getValue());
    }

    @Override
    protected BusinessHandler<InvTransactionDTO> getBusinessHandler() {
        return new GRProdTransactionBusiness(this);
    }

    @Override
    protected void validateBeforeCommit(
            RequestContext context,
            Connection connection,
            InvHeader header,
            RefTransactionResponse response,
            Set<Long> deleteIds
    ) throws Exception {
        Map<Long, Line> lines = new LinkedHashMap<>();
        try (Stream<InvTransaction> stream = invTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), header.getId())) {
            stream.forEach(value -> lines.put(value.getId(), Line.from(value)));
        }
        Optional.ofNullable(deleteIds).orElse(Set.of()).forEach(lines::remove);
        response.getInvTransactionDTOMap().values().stream()
                .filter(Objects::nonNull)
                .forEach(value -> lines.put(value.getId(), Line.from(value)));
        if (lines.isEmpty()) {
            return;
        }
        lines.values().forEach(this::validateRequired);
        Set<Long> orderIds = lines.values().stream()
                .map(Line::orderId)
                .collect(Collectors.toCollection(TreeSet::new));
        lock(connection, context.getCompanyId(), orderIds);

        Map<Long, PrdOrdReceiptDTO> byOrder = Optional.ofNullable(
                        receiptAPI.calculateReceipts(
                                context,
                                PrdOrdReceiptReq.builder()
                                        .productionOrderIds(new ArrayList<>(orderIds))
                                        .excludeInventoryHeaderId(header.getId())
                                        .build()))
                .orElse(List.of())
                .stream()
                .collect(Collectors.toMap(
                        PrdOrdReceiptDTO::getProductionOrderId,
                        Function.identity()));
        Map<Key, BigDecimal> requested = lines.values().stream()
                .collect(Collectors.groupingBy(
                        line -> new Key(line.orderId(), line.itemId()),
                        Collectors.reducing(BigDecimal.ZERO, Line::quantity, BigDecimal::add)));

        for (Map.Entry<Key, BigDecimal> entry : requested.entrySet()) {
            Key key = entry.getKey();
            PrdOrdReceiptDTO order = byOrder.get(key.orderId());
            Line sample = lines.values().stream()
                    .filter(line -> Objects.equals(line.orderId(), key.orderId()))
                    .findFirst()
                    .orElseThrow();
            if (order == null
                    || !Objects.equals(order.getProductionOrderCode(), sample.orderCode())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gr_prod_validate_invalid_production_order,
                        key.orderId(), sample.orderCode());
            }
            if (!Objects.equals(order.getProductItemId(), key.itemId())) {
                // Dong phe pham (ma hang khac thanh pham cua LSX, lay tu phieu xac nhan san xuat): van bat buoc dung LSX
                // va nha may san xuat, khong doi soat ma hang / don vi / so luong con lai cua thanh pham
                validateProductionSites(lines.values(), order);
                continue;
            }
            if (!ProductionInventoryUtils.sameUnit(order.getProductUnit(), sample.baseUnit())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gr_prod_validate_unit_mismatch,
                        order.getProductionOrderCode(), order.getProductUnit(), sample.baseUnit());
            }
            validateProductionSites(lines.values(), order);
            BigDecimal available = ProductionInventoryUtils.nonNegative(order.getAvailableQuantity());
            if (entry.getValue().compareTo(available.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gr_prod_validate_exceed_available,
                        order.getProductionOrderCode(), order.getProductItemCode(), available);
            }
        }
    }

    /** Doi soat lai phieu da luu khi gui duyet va ngay truoc khi ghi so. */
    public void validatePersisted(RequestContext context, InvHeader header) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            validateBeforeCommit(context, connection, header, new RefTransactionResponse(), Set.of());
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot validate GR-PROD availability", exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void validateRequired(Line line) {
        if (line.orderId() == null
                || !StringUtils.hasText(line.orderCode())
                || line.itemId() == null
                || line.quantity() == null
                || line.quantity().signum() <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.gr_prod_validate_required_production_order);
        }
    }

    private void validateProductionSites(
            Iterable<Line> lines,
            PrdOrdReceiptDTO order
    ) {
        if (order.getProductionSiteId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.gr_prod_validate_production_site_required,
                    order.getProductionOrderCode());
        }
        for (Line line : lines) {
            if (Objects.equals(line.orderId(), order.getProductionOrderId())
                    && !Objects.equals(line.siteId(), order.getProductionSiteId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.gr_prod_validate_production_site_mismatch,
                        order.getProductionOrderCode(), order.getProductionSiteId(),
                        line.itemCode() == null ? line.itemId() : line.itemCode(),
                        line.siteCode() == null ? line.siteId() : line.siteCode());
            }
        }
    }

    // Dung cung cong thuc khoa voi GI/GR-MATERIAL de moi bien dong cung LSX chay tuan tu.
    private void lock(Connection connection, Long companyId, Set<Long> orderIds) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT pg_advisory_xact_lock(?)")) {
            for (Long orderId : orderIds) {
                statement.setLong(1, ProductionInventoryUtils.productionOrderLockKey(companyId, orderId));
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
            String baseUnit,
            BigDecimal quantity
    ) {
        static Line from(InvTransaction value) {
            return new Line(
                    value.getPrdOrdId(), value.getPrdOrdCode(), value.getItemId(), null,
                    value.getSiteId(), null, value.getUnitBase(),
                    value.getBaseQuantity() == null ? value.getQuantity() : value.getBaseQuantity());
        }

        static Line from(InvTransactionDTO value) {
            return new Line(
                    value.getPrdOrdId(), value.getPrdOrdCode(), value.getItemId(), value.getItemCode(),
                    value.getSiteId(), value.getSiteCode(), value.getUnitBase(),
                    value.getBaseQuantity() == null ? value.getQuantity() : value.getBaseQuantity());
        }
    }
}
