package com.xdp.inv.handler.transaction;

import com.xdp.inv.handler.transaction.gi.GITransactionHandler;
import com.xdp.inv.handler.transaction.gi.material.GIMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.GRTransactionHandler;
import com.xdp.inv.handler.transaction.gr.material.GRMaterialTransactionHandler;
import com.xdp.inv.handler.transaction.gr.product.GRProdTransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ProductionTransactionFallbackTest {
    @Test
    void productionClassesRemainAvailableButAreNotRegisteredAsSpringHandlers() {
        Set<String> handlers = new ClassPathScanningCandidateComponentProvider(true)
                .findCandidateComponents("com.xdp.inv.handler.transaction").stream()
                .map(BeanDefinition::getBeanClassName).collect(Collectors.toSet());
        assertThat(handlers).contains(GRTransactionHandler.class.getName(), GITransactionHandler.class.getName())
                .doesNotContain(GRProdTransactionHandler.class.getName(), GRMaterialTransactionHandler.class.getName(),
                        GIMaterialTransactionHandler.class.getName());
    }

    @ParameterizedTest
    @CsvSource({"GI-MATERIAL,GI", "GR-MATERIAL,GR", "GR-PROD,GR"})
    void savesViaRegularHandlerWithoutRequiringLineProductionOrderFields(String type, String transaction) {
        RequestContext context = RequestContext.of(665005190681088L, "tester");
        InvHeader header = InvHeader.builder().id(698698033245952L).transaction(transaction).transType(type).build();
        InvTransactionDTO line = InvTransactionDTO.builder().id(698698033549056L).itemId(695815752148480L)
                .itemCode("TP6308").unit("KG").quantity(new BigDecimal("100")).build();
        TransactionRequest<InvTransactionDTO> request = TransactionRequest.<InvTransactionDTO>builder()
                .transactions(List.of(line)).build();
        GRTransactionHandler receipts = spy(new GRTransactionHandler());
        GITransactionHandler issues = spy(new GITransactionHandler());
        BaseTransactionHandler<InvTransactionDTO> expected = "GR".equals(transaction) ? receipts : issues;
        doReturn(Map.of()).when(expected).processSave(context, header, request);
        TransactionProcessor processor = new TransactionProcessor();
        ReflectionTestUtils.setField(processor, "handlers", List.of(receipts, issues));
        ReflectionTestUtils.setField(processor, "itemWarehouseAllocationService", mock(ItemWarehouseAllocationService.class));
        ReflectionTestUtils.setField(processor, "invTransactionRepo",
                new StaticListableBeanFactory().getBeanProvider(InvTransactionRepo.class));
        ReflectionTestUtils.setField(processor, "wmsConfigService",
                new StaticListableBeanFactory().getBeanProvider(WmsConfigService.class));

        assertThat(processor.process(context, type, header, request)).isEmpty();
        verify(expected).processSave(context, header, request);
        assertThat(line.getPrdOrdId()).isNull();
        assertThat(line.getPrdOrdCode()).isNull();
    }
}
