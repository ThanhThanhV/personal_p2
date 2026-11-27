package com.xdp.inv.service.stock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.InvalidDataAccessResourceUsageException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InventoryDocumentValidatorTest {

    @ParameterizedTest
    @CsvSource({"DOCUMENT-CANCEL,false", "DOCUMENT-REPOST,true", "GR-PO,true"})
    void onlyCancellationKeepsLegacyDuplicateLines(String refType, boolean checkDuplicates) {
        InvHeader header = InvHeader.builder().id(1L).transaction("GR").status(5).refType(refType).build();
        InvHeaderDTO dto = InvHeaderDTO.builder().id(1L).transaction("GR").status(2).refType(refType).build();
        assertThat(InventoryDocumentValidator.Document.of(header).checkDuplicates()).isEqualTo(checkDuplicates);
        assertThat(InventoryDocumentValidator.Document.of(dto).checkDuplicates()).isEqualTo(checkDuplicates);
        assertThat(new InventoryDocumentValidator.Document(1L, "GR-1", "GR", false).checkDuplicates()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"GI,5,true", "GI,2,true", "GI,1,false", "GI,4,false", "GR,5,false",
            "ADJ-OUT,5,true", "ADJ-IN,5,false", "TRANSFER,2,true"})
    void onlyUnpostedConsumptionSubtractsFromCurrentStock(String transaction, int status, boolean check) {
        InvHeader header = InvHeader.builder().id(1L).transaction(transaction).status(status).build();
        assertThat(InventoryDocumentValidator.Document.of(header).checkStock()).isEqualTo(check);
        header.setRefType("DOCUMENT-CANCEL");
        assertThat(InventoryDocumentValidator.Document.of(header).checkStock()).isFalse();
        header.setRefType("DOCUMENT-REPOST");
        assertThat(InventoryDocumentValidator.Document.of(header).checkStock()).isFalse();
        InvHeaderDTO dto = InvHeaderDTO.builder().id(1L).transaction(transaction).status(status)
                .refType("DOCUMENT-REPOST").build();
        assertThat(InventoryDocumentValidator.Document.of(dto).checkStock()).isFalse();
    }

    @Test
    void configurationFailureStopsBeforeTheDocumentQuery() {
        ConfigService config = mock(ConfigService.class);
        InvTransactionRepo repo = mock(InvTransactionRepo.class);
        RequestContext context = RequestContext.of(137L, "test");
        BusinessException failure = new BusinessException(ValidationCode.item_site_config_required);
        when(config.isCompany(context)).thenThrow(failure);
        InventoryDocumentValidator validator = new InventoryDocumentValidator(config, repo, new ObjectMapper(), mock(MdInventoryCatalog.class));
        assertThatThrownBy(() -> validator.validate(context,
                List.of(new InventoryDocumentValidator.Document(1L, "GR-1", "GR", false)))).isSameAs(failure);
        verifyNoInteractions(repo);
    }

    @Test
    void queryFailureKeepsTheCauseForDiagnosticsButReturnsTheManagedBusinessError() {
        ConfigService config = mock(ConfigService.class);
        InvTransactionRepo repo = mock(InvTransactionRepo.class);
        RequestContext context = RequestContext.of(137L, "test");
        when(config.isCompany(context)).thenReturn(true);
        InvalidDataAccessResourceUsageException cause = new InvalidDataAccessResourceUsageException("SQL fixture");
        when(repo.findInventoryDocumentViolation(anyLong(), anyBoolean(), anyString(), anyString())).thenThrow(cause);
        InventoryDocumentValidator validator = new InventoryDocumentValidator(config, repo, new ObjectMapper(), mock(MdInventoryCatalog.class));

        // Lỗi truy cập DB phải chặn lưu, không bị hiểu thành danh sách vi phạm rỗng.
        assertThatThrownBy(() -> validator.validate(context,
                new InventoryDocumentValidator.Document(1L, "GI-1", "GI", true)))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_datasource_unavailable
                            .getCode());
                    assertThat(failure.getMessage()).isEqualTo(ValidationCode.inv_header_validate_datasource_unavailable
                            .getMsg());
                    assertThat(failure.getCause()).isSameAs(cause);
                });
    }
}
