package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteHistoryCustomRepo;
import com.xdp.inv.repository.custom.ItemWarehouseHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotBindingCustomRepo;
import com.xdp.inv.repository.custom.LotHistoryCustomRepo;
import com.xdp.inv.repository.custom.LotMasterCustomRepo;
import com.xdp.inv.repository.custom.ManualLotReceiptCustomRepo;
import com.xdp.inv.service.ManualLotReceiptResolver.PendingBinding;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

// Xác minh writer cuối luồng và connection transaction bằng mock, không dùng DB.
class ManualLotReceiptBatchSaveTest {

    private final DataSource dataSource = mock(DataSource.class);

    private final Connection connection = mock(Connection.class);

    private final RequestContext context = RequestContext.of(137L, "tester");

    private final TestHandler handler = new TestHandler();

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.bindResource(dataSource, new ConnectionHolder(connection));
        handler.manualLotReceiptCustomRepo = mock(ManualLotReceiptCustomRepo.class);
        handler.lotBindingCustomRepo = mock(LotBindingCustomRepo.class);
        handler.itemSiteCustomRepo = mock(ItemSiteCustomRepo.class);
        handler.itemSiteHistoryCustomRepo = mock(ItemSiteHistoryCustomRepo.class);
        handler.itemWarehouseHistoryCustomRepo = mock(ItemWarehouseHistoryCustomRepo.class);
        handler.lotMasterCustomRepo = mock(LotMasterCustomRepo.class);
        handler.lotHistoryCustomRepo = mock(LotHistoryCustomRepo.class);
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.unbindResource(dataSource);
    }

    @Test
    void finalSaveWritesCatalogThenBindingAndMasterOnTheSameConnection() {
        CalculationResult result = result();

        handler.save(result);

        InOrder order = inOrder(handler.manualLotReceiptCustomRepo, handler.lotBindingCustomRepo, handler.lotMasterCustomRepo);
        order.verify(handler.manualLotReceiptCustomRepo).processUpdateReceiptDates(connection, context, result.getReceiptCatalogUpdates());
        order.verify(handler.lotBindingCustomRepo).processSaveAll(connection, context, result.getLotBindings());
        order.verify(handler.lotMasterCustomRepo).processSaveAll(connection, context, result.getLots());
    }

    @Test
    void autoCatalogInsertRunsBeforeBindingAndFailureStopsAllStockWrites() {
        CalculationResult result = result();
        result.setReceiptCatalogInserts(List.of(LotCatalog.builder().id(51L).companyId(137L).build()));
        BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_persistence_failed);
        doThrow(failure).when(handler.manualLotReceiptCustomRepo)
                .processInsertCatalogs(connection, context, result.getReceiptCatalogInserts());
        assertThatThrownBy(() -> handler.save(result)).isSameAs(failure);
        verifyNoInteractions(handler.lotBindingCustomRepo, handler.itemSiteCustomRepo,
                handler.itemSiteHistoryCustomRepo, handler.itemWarehouseHistoryCustomRepo,
                handler.lotMasterCustomRepo, handler.lotHistoryCustomRepo);
    }

    @Test
    void failedCatalogUpdateAbortsBeforeBindingStockAndHistoryWrites() {
        CalculationResult result = result();
        BusinessException failure = new BusinessException(ValidationCode.lot_policy_catalog_not_eligible);
        doThrow(failure).when(handler.manualLotReceiptCustomRepo)
                .processUpdateReceiptDates(connection, context, result.getReceiptCatalogUpdates());

        assertThatThrownBy(() -> handler.save(result)).isSameAs(failure);

        verifyNoInteractions(handler.lotBindingCustomRepo, handler.itemSiteCustomRepo,
                handler.itemSiteHistoryCustomRepo, handler.itemWarehouseHistoryCustomRepo,
                handler.lotMasterCustomRepo, handler.lotHistoryCustomRepo);
    }

    private static CalculationResult result() {
        return CalculationResult.builder()
                .receiptCatalogUpdates(List.of(LotCatalog.builder().id(50L).companyId(137L).build()))
                .lotBindings(List.of(new PendingBinding(LotBinding.builder().id(60L).companyId(137L).build(), true)))
                .lots(List.of(LotMasterDTO.builder().id(70L).companyId(137L).build()))
                .build();
    }

    private final class TestHandler extends AbstractCalculationHandler {

        @Override
        public DataSource getDataSource(RequestContext context) {
            return dataSource;
        }

        private void save(CalculationResult result) {
            saveBatchAll(context, InvHeaderDTO.builder().id(100L).build(), result, false);
        }

        @Override
        protected void saveBatchOptionAll(Connection connection, RequestContext context,
                                          InvHeaderDTO header, CalculationResult result, boolean isSourceOther) {
            // Test chỉ kiểm tra writer chung; phần tùy chọn GR đã có test riêng.
        }
    }
}
