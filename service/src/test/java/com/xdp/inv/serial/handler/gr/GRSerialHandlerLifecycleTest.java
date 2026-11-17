package com.xdp.inv.serial.handler.gr;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.cancel_document.GRSerialCancelDocumentHandler;
import com.xdp.inv.serial.handler.import_data.SerialImportHandler;
import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
import com.xdp.inv.serial.support.SerialDocumentReversalSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GRSerialHandlerLifecycleTest {

    private static final Long COMPANY_ID = 137L;
    private static final Long HEADER_ID = 100L;
    private static final Long TRANSACTION_ID = 200L;
    private static final Long ITEM_ID = 300L;
    private static final RequestContext CONTEXT = RequestContext.of(COMPANY_ID, "test");

    @Mock InvTransactionRepo transactionRepository;
    @Mock MdInventoryCatalog mdCatalog;
    @Mock LotTransactionRepo lotTransactionRepository;
    @Mock InvHeaderRepo headerRepository;
    @Mock SerialRepo serialRepository;
    @Mock SerialTransactionRepo serialTransactionRepository;
    @Mock SerialInventoryRepo serialInventoryRepository;
    @Mock SerialInventoryCustomRepo customRepository;
    @Mock SerialCodeGenerationSupport codeGenerationSupport;
    @Mock com.xdp.inv.serial.support.SupplierSerialSupport supplierSerialSupport;
    @Mock EntityManager entityManager;

    GRSerialHandler draftService;
    GRSerialHandler approvalService;
    SerialImportHandler importService;
    GRSerialCancelDocumentHandler cancelDocumentHandler;

    @BeforeEach
    void setUp() {
        SerialTransactionSupport transactionSupport = new SerialTransactionSupport(
                transactionRepository, mdCatalog);
        SerialReservationSupport reservationSupport = new SerialReservationSupport(
                serialTransactionRepository, customRepository);
        draftService = new GRSerialHandler(
                transactionSupport, transactionRepository, serialRepository,
                serialTransactionRepository, customRepository, reservationSupport,
                codeGenerationSupport, entityManager, supplierSerialSupport);
        approvalService = draftService;
        importService = new SerialImportHandler(
                transactionSupport, headerRepository, mdCatalog,
                serialTransactionRepository, serialRepository,
                customRepository, reservationSupport, entityManager,
                mock(com.xdp.inv.serial.support.SupplierSerialSupport.class),
                codeGenerationSupport);
        SerialDocumentReversalSupport reversalSupport = new SerialDocumentReversalSupport(
                transactionSupport, headerRepository, transactionRepository,
                serialRepository, serialTransactionRepository, serialInventoryRepository,
                customRepository);
        cancelDocumentHandler = new GRSerialCancelDocumentHandler(
                transactionSupport, reversalSupport, serialRepository, customRepository);
    }

    @Test
    void taoNhapKhoSinhMaSystemNgayVaGhiTheoHaiBatch() {
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction(2)));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(true)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        when(codeGenerationSupport.generate(CONTEXT, 2))
                .thenReturn(List.of("SERIAL-1", "SERIAL-2"));

        draftService.create(CONTEXT, HEADER_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> serialCaptor = ArgumentCaptor.forClass(List.class);
        verify(customRepository, times(1)).insertSerials(eq(CONTEXT), serialCaptor.capture());
        verify(customRepository, times(1)).insertSerialTransactions(eq(CONTEXT), anyList());
        assertThat(serialCaptor.getValue()).hasSize(2).allSatisfy(serial -> {
            assertThat(serial.getSerialCode()).isNotBlank();
            assertThat(serial.getSupplierSerialCode()).isNull();
            assertThat(serial.getSourceType()).isEqualTo("system");
            assertThat(serial.getState()).isEqualTo("DRAFT");
        });
    }

    @Test
    void taoNhapKhoSupplierKhongGoiMdVaClaimPoolDaImport() {
        InvTransaction transaction = transaction(2);
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(false)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));

        draftService.create(CONTEXT, HEADER_ID);

        verify(codeGenerationSupport, never()).generate(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt());
        verify(supplierSerialSupport).claimAvailable(
                eq(CONTEXT), eq(List.of(transaction)),
                org.mockito.ArgumentMatchers.anyMap());
    }

    @Test
    void taoNhapKhoCoSnapshotSupplierKhongClaimPoolTruoc() {
        InvTransaction transaction = transaction(1);
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(false)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(HEADER_ID).transaction("GR")
                .serials(List.of(SerialDTO.builder()
                        .itemCode("PHONE-01").supplierSerialCode("IMEI-001").build()))
                .build();

        draftService.handle(new SerialCommand(
                CONTEXT, header, SerialOperation.GR, SerialAction.CREATE));

        verify(supplierSerialSupport, never()).claimAvailable(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.anyMap());
    }

    @Test
    void capNhatNhapKhoTangSoLuongChiTaoThemPhanChenhLech() {
        InvTransaction current = transaction(3);
        List<SerialTransaction> histories = List.of(
                history(601L, TRANSACTION_ID, 501L, "DRAFT"),
                history(602L, TRANSACTION_ID, 502L, "DRAFT"));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(current));
        when(serialTransactionRepository.findByCompanyIdAndHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(List.of(TRANSACTION_ID));
        when(transactionRepository.findAllByCompanyIdAndIdIn(
                COMPANY_ID, Set.of(TRANSACTION_ID))).thenReturn(List.of(current));
        when(serialTransactionRepository.findByCompanyIdAndTransactionIdIn(
                COMPANY_ID, Set.of(TRANSACTION_ID))).thenReturn(histories);
        when(serialRepository.countGroupByTransactionId(
                COMPANY_ID, Set.of(TRANSACTION_ID)))
                .thenReturn(List.<Object[]>of(new Object[]{TRANSACTION_ID, 2L}));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(true)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        when(codeGenerationSupport.generate(CONTEXT, 1))
                .thenReturn(List.of("SERIAL-3"));

        draftService.update(CONTEXT, HEADER_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> serialCaptor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerials(eq(CONTEXT), serialCaptor.capture());
        assertThat(serialCaptor.getValue()).hasSize(1);
        verify(customRepository).insertSerialTransactions(eq(CONTEXT), anyList());
        verify(serialRepository, never()).deleteByCompanyIdAndIdIn(eq(COMPANY_ID), anySet());
    }

    @Test
    void capNhatNhapKhoGiamSoLuongXoaDungCacSlotCuoiTheoTapHop() {
        InvTransaction current = transaction(1);
        List<SerialTransaction> histories = List.of(
                history(601L, TRANSACTION_ID, 501L, "DRAFT"),
                history(602L, TRANSACTION_ID, 502L, "DRAFT"),
                history(603L, TRANSACTION_ID, 503L, "DRAFT"));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(current));
        when(serialTransactionRepository.findByCompanyIdAndHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(List.of(TRANSACTION_ID));
        when(transactionRepository.findAllByCompanyIdAndIdIn(
                COMPANY_ID, Set.of(TRANSACTION_ID))).thenReturn(List.of(current));
        when(serialTransactionRepository.findByCompanyIdAndTransactionIdIn(
                COMPANY_ID, Set.of(TRANSACTION_ID))).thenReturn(histories);
        when(serialRepository.countGroupByTransactionId(
                COMPANY_ID, Set.of(TRANSACTION_ID)))
                .thenReturn(List.<Object[]>of(new Object[]{TRANSACTION_ID, 3L}));
        when(serialRepository.findAllByCompanyIdAndIdIn(
                COMPANY_ID, Set.of(502L, 503L))).thenReturn(List.of(
                Serial.builder().id(502L).sourceType("system").build(),
                Serial.builder().id(503L).sourceType("system").build()));

        draftService.update(CONTEXT, HEADER_ID);

        verify(serialTransactionRepository).deleteByCompanyIdAndIdIn(
                COMPANY_ID, Set.of(602L, 603L));
        verify(serialRepository).deleteByCompanyIdAndIdIn(
                COMPANY_ID, Set.of(502L, 503L));
        verify(customRepository, never()).insertSerials(eq(CONTEXT), anyList());
    }

    @Test
    void capNhatNhapKhoXoaTransactionCuVaTaoTransactionMoiTheoNhom() {
        Long addedTransactionId = 201L;
        Long deletedTransactionId = 202L;
        InvTransaction added = transaction(addedTransactionId, 2);
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(added));
        when(serialTransactionRepository.findByCompanyIdAndHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(List.of(deletedTransactionId));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(true)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        when(codeGenerationSupport.generate(CONTEXT, 2))
                .thenReturn(List.of("SERIAL-4", "SERIAL-5"));

        draftService.update(CONTEXT, HEADER_ID);

        verify(serialRepository).findByCompanyIdAndSourceTransactionIdInAndState(
                COMPANY_ID, Set.of(deletedTransactionId), "DRAFT");
        verify(serialTransactionRepository).deleteByCompanyIdAndTransactionIdIn(
                COMPANY_ID, Set.of(deletedTransactionId));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> serialCaptor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerials(eq(CONTEXT), serialCaptor.capture());
        assertThat(serialCaptor.getValue()).hasSize(2)
                .allSatisfy(serial -> assertThat(serial.getSourceTransactionId())
                        .isEqualTo(addedTransactionId));
        verify(customRepository).insertSerialTransactions(eq(CONTEXT), anyList());
    }

    @Test
    void capNhatNhapKhoDoiItemXoaSlotCuVaTaoLaiTheoItemMoi() {
        Long newItemId = 301L;
        InvTransaction current = transaction(2);
        current.setItemId(newItemId);
        List<SerialTransaction> oldHistories = List.of(
                history(601L, TRANSACTION_ID, 501L, "DRAFT"),
                history(602L, TRANSACTION_ID, 502L, "DRAFT"));
        ItemDTO newItem = ItemDTO.builder().id(newItemId).companyId(COMPANY_ID)
                .code("PHONE-02").serialRequired(true).serialSupplierRequired(false).build();
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(current));
        when(serialTransactionRepository.findByCompanyIdAndHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(List.of(TRANSACTION_ID));
        when(transactionRepository.findAllByCompanyIdAndIdIn(
                COMPANY_ID, Set.of(TRANSACTION_ID))).thenReturn(List.of(current));
        when(serialTransactionRepository.findByCompanyIdAndTransactionIdIn(
                COMPANY_ID, Set.of(TRANSACTION_ID))).thenReturn(oldHistories);
        when(serialRepository.countGroupByTransactionId(
                COMPANY_ID, Set.of(TRANSACTION_ID)))
                .thenReturn(List.<Object[]>of(new Object[]{TRANSACTION_ID, 2L}));
        when(serialRepository.findByCompanyIdAndSourceTransactionIdInAndState(
                COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT")).thenReturn(List.of(
                Serial.builder().id(501L).sourceType("system").build(),
                Serial.builder().id(502L).sourceType("system").build()));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(newItemId))))
                .thenReturn(Map.of(newItem.getId(), newItem));
        when(codeGenerationSupport.generate(CONTEXT, 2))
                .thenReturn(List.of("SERIAL-6", "SERIAL-7"));

        draftService.update(CONTEXT, HEADER_ID);

        verify(serialRepository).findByCompanyIdAndSourceTransactionIdInAndState(
                COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT");
        verify(serialTransactionRepository).deleteByCompanyIdAndTransactionIdIn(
                COMPANY_ID, Set.of(TRANSACTION_ID));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> serialCaptor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerials(eq(CONTEXT), serialCaptor.capture());
        assertThat(serialCaptor.getValue()).hasSize(2).allSatisfy(serial -> {
            assertThat(serial.getItemId()).isEqualTo(newItemId);
            assertThat(serial.getItemCode()).isEqualTo("PHONE-02");
        });
    }

    @Test
    void huyNhapKhoNhapXoaHistoryVaMasterTheoTapHop() {
        List<SerialTransaction> drafts = List.of(
                history(601L, TRANSACTION_ID, 501L, "DRAFT"),
                history(602L, TRANSACTION_ID, 502L, "DRAFT"));
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(drafts);
        when(serialRepository.findAllByCompanyIdAndIdIn(
                COMPANY_ID, Set.of(501L, 502L))).thenReturn(List.of(
                Serial.builder().id(501L).sourceType("system").build(),
                Serial.builder().id(502L).sourceType("system").build()));

        draftService.cancel(CONTEXT, HEADER_ID);

        verify(serialTransactionRepository, times(1))
                .deleteByCompanyIdAndHeaderIdAndState(COMPANY_ID, HEADER_ID, "DRAFT");
        verify(serialRepository, times(1))
                .deleteByCompanyIdAndIdIn(COMPANY_ID, Set.of(501L, 502L));
    }

    @Test
    void huyDraftDonMasterSystemLegacyKhongCoHistoryTheoTapTransaction() {
        InvTransaction transaction = transaction(5);
        List<Serial> orphanMasters = List.of(
                Serial.builder().id(501L).sourceType("system").state("DRAFT")
                        .sourceTransactionId(TRANSACTION_ID).build(),
                Serial.builder().id(502L).sourceType("system").state("DRAFT")
                        .sourceTransactionId(TRANSACTION_ID).build());
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(List.of());
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction));
        when(serialRepository.findByCompanyIdAndSourceTransactionIdInAndState(
                COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT")).thenReturn(orphanMasters);

        draftService.cancel(CONTEXT, HEADER_ID);

        verify(serialTransactionRepository, never())
                .deleteByCompanyIdAndHeaderIdAndState(COMPANY_ID, HEADER_ID, "DRAFT");
        verify(serialRepository).deleteByCompanyIdAndIdIn(
                COMPANY_ID, Set.of(501L, 502L));
    }

    @Test
    void duyetMotNghinSerialChiDocVaGhiTheoNhomBulk() {
        List<InvTransaction> transactions = IntStream.range(0, 1_000)
                .mapToObj(index -> transaction(10_000L + index, 1))
                .toList();
        List<Serial> serials = transactions.stream()
                .<Serial>map(transaction -> Serial.builder()
                        .id(20_000L + transaction.getId())
                        .companyId(COMPANY_ID).itemId(ITEM_ID)
                        .serialCode("serial_" + transaction.getId())
                        .sourceTransactionId(transaction.getId()).state("DRAFT").build())
                .toList();
        List<SerialTransaction> histories = transactions.stream()
                .map(transaction -> history(
                        30_000L + transaction.getId(), transaction.getId(),
                        20_000L + transaction.getId(), "DRAFT"))
                .toList();
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(transactions.stream());
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(true)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        when(serialRepository.findByCompanyIdAndSourceTransactionIdInAndState(
                eq(COMPANY_ID), anySet(), eq("DRAFT"))).thenReturn(serials);
        when(serialTransactionRepository.findByCompanyIdAndTransactionIdInAndState(
                eq(COMPANY_ID), anySet(), eq("DRAFT"))).thenReturn(histories);
        when(customRepository.activateSerials(eq(CONTEXT), anyList())).thenReturn(1_000);
        when(customRepository.activateSerialTransactions(eq(CONTEXT), anyList())).thenReturn(1_000);

        approvalService.approve(CONTEXT, HEADER_ID);

        verify(serialRepository, times(1)).findByCompanyIdAndSourceTransactionIdInAndState(
                eq(COMPANY_ID), anySet(), eq("DRAFT"));
        verify(serialTransactionRepository, times(1))
                .findByCompanyIdAndTransactionIdInAndState(
                        eq(COMPANY_ID), anySet(), eq("DRAFT"));
        verify(codeGenerationSupport, never()).generate(CONTEXT, 1_000);
        verify(customRepository, times(1)).activateSerials(eq(CONTEXT), anyList());
        verify(customRepository, times(1)).activateSerialTransactions(eq(CONTEXT), anyList());
        verify(customRepository, times(1)).insertInventories(eq(CONTEXT), anyList());
    }

    @Test
    void importNhaCungCapChuanHoaMaVaCapNhatMotBatch() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
                .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
                .serialCode("SUP-001").supplierSerialCode("SUP-001")
                .sourceType("supplier").state("DRAFT").build();
        stubImport(List.of(serial), 1, false);
        ImportSerials request = importRequest(List.of(serialDto("  sup-001  ")));

        ImportResult result = importService.importData(CONTEXT, request);

        assertThat(result.isSuccess()).isTrue();
        assertThat(serial.getSerialCode()).isEqualTo("SUP-001");
        assertThat(serial.getSupplierSerialCode()).isEqualTo("SUP-001");
        verify(customRepository, times(1)).claimSupplierSerials(eq(CONTEXT), anyList());
        verify(customRepository, times(1)).insertSerialTransactions(eq(CONTEXT), anyList());
    }

    @Test
    void importTrucTiepTrongGrTaoMasterMoiVaClaimTrongCungLanLuu() {
        when(headerRepository.findByCompanyIdAndId(COMPANY_ID, HEADER_ID))
                .thenReturn(Optional.of(InvHeader.builder().id(HEADER_ID)
                        .companyId(COMPANY_ID).transaction("GR").build()));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction(1)));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(false)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(List.of());
        when(serialRepository.findSerialsByHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(List.of());
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                COMPANY_ID, Set.of("IMEI-NEW-001"))).thenReturn(List.of());
        when(codeGenerationSupport.generate(CONTEXT, 1))
                .thenReturn(List.of("SERIAL-NEW-001"));
        when(customRepository.claimSupplierSerials(eq(CONTEXT), anyList())).thenReturn(1);
        SerialDTO row = SerialDTO.builder().itemCode("PHONE-01")
                .supplierSerialCode("IMEI-NEW-001").build();

        ImportResult result = importService.importData(
                CONTEXT, importRequest(List.of(row)));

        assertThat(result.isSuccess()).isTrue();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> inserted = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerials(eq(CONTEXT), inserted.capture());
        assertThat(inserted.getValue()).singleElement().satisfies(serial -> {
            assertThat(serial.getSerialCode()).isEqualTo("SERIAL-NEW-001");
            assertThat(serial.getSupplierSerialCode()).isEqualTo("IMEI-NEW-001");
        });
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> claimed = ArgumentCaptor.forClass(List.class);
        verify(customRepository).claimSupplierSerials(eq(CONTEXT), claimed.capture());
        assertThat(claimed.getValue()).singleElement().satisfies(serial ->
                assertThat(serial.getSourceTransactionId()).isEqualTo(TRANSACTION_ID));
        verify(customRepository).insertSerialTransactions(eq(CONTEXT), anyList());
    }

    @Test
    void importTrucTiepTaiSuDungMaCuVaChiTaoMasterConThieu() {
        Serial existing = Serial.builder().id(501L).companyId(COMPANY_ID)
                .itemId(ITEM_ID).itemCode("PHONE-01")
                .serialCode("SERIAL-OLD-001").supplierSerialCode("IMEI-OLD-001")
                .sourceType("supplier").state("DRAFT").version(0L).build();
        when(headerRepository.findByCompanyIdAndId(COMPANY_ID, HEADER_ID))
                .thenReturn(Optional.of(InvHeader.builder().id(HEADER_ID)
                        .companyId(COMPANY_ID).transaction("GR").build()));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction(2)));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(false)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(List.of());
        when(serialRepository.findSerialsByHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(List.of());
        when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                COMPANY_ID, Set.of("IMEI-OLD-001", "IMEI-NEW-002")))
                .thenReturn(List.of(existing));
        when(codeGenerationSupport.generate(CONTEXT, 1))
                .thenReturn(List.of("SERIAL-NEW-002"));
        when(customRepository.claimSupplierSerials(eq(CONTEXT), anyList())).thenReturn(2);

        importService.importData(CONTEXT, importRequest(List.of(
                SerialDTO.builder().itemCode("PHONE-01")
                        .supplierSerialCode("IMEI-OLD-001").build(),
                SerialDTO.builder().itemCode("PHONE-01")
                        .supplierSerialCode("IMEI-NEW-002").build())));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> inserted = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertSerials(eq(CONTEXT), inserted.capture());
        assertThat(inserted.getValue()).singleElement().satisfies(serial -> {
            assertThat(serial.getSerialCode()).isEqualTo("SERIAL-NEW-002");
            assertThat(serial.getSupplierSerialCode()).isEqualTo("IMEI-NEW-002");
        });
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Serial>> claimed = ArgumentCaptor.forClass(List.class);
        verify(customRepository).claimSupplierSerials(eq(CONTEXT), claimed.capture());
        assertThat(claimed.getValue()).extracting(Serial::getSupplierSerialCode)
                .containsExactly("IMEI-OLD-001", "IMEI-NEW-002");
        verify(codeGenerationSupport).generate(CONTEXT, 1);
    }

    @Test
    void importNhaCungCapChoDieuChinhTangDungChungCoCheNhap() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
                .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
                .serialCode("ADJ-SUP-001").supplierSerialCode("ADJ-SUP-001")
                .sourceType("supplier").state("DRAFT").build();
        stubImport(List.of(serial), 1, false, "ADJ-IN");

        ImportResult result = importService.importData(
                CONTEXT, importRequest(List.of(serialDto("ADJ-SUP-001"))));

        assertThat(result.isSuccess()).isTrue();
        assertThat(serial.getSerialCode()).isEqualTo("ADJ-SUP-001");
    }

    @Test
    void importGrTuChoiSerialCuaHangHoaKhongCoTrongGiaoDich() {
        when(headerRepository.findByCompanyIdAndId(COMPANY_ID, HEADER_ID))
                .thenReturn(Optional.of(InvHeader.builder().id(HEADER_ID)
                        .companyId(COMPANY_ID).transaction("GR").build()));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction(1)));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(false)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));

        ImportResult result = importService.importData(CONTEXT, importRequest(List.of(
                SerialDTO.builder().checkId(7001L).itemCode("ITEM-KHONG-CO")
                        .supplierSerialCode("SUP-OUTSIDE-001").build())));

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getSuccessCount()).isZero();
        assertThat(result.getErrors().getRows()).containsOnlyKeys(7001L);
        assertThat(result.getErrors().getRows().get(7001L)).singleElement()
                .satisfies(message -> assertThat(message.getField()).isEqualTo("itemCode"));
        verify(customRepository, never()).insertSerials(eq(CONTEXT), anyList());
        verify(customRepository, never()).claimSupplierSerials(eq(CONTEXT), anyList());
    }

    @Test
    void importLaiChoPhepHaiSerialTrongCungPhieuDoiMaChoNhau() {
        Serial first = Serial.builder().id(501L).companyId(COMPANY_ID)
                .serialCode("SUP-001").supplierSerialCode("SUP-001")
                .sourceType("supplier").state("DRAFT").version(4L).build();
        Serial second = Serial.builder().id(502L).companyId(COMPANY_ID)
                .serialCode("SUP-002").supplierSerialCode("SUP-002")
                .sourceType("supplier").state("DRAFT").version(7L).build();
        stubImport(List.of(first, second), 2, false);

        importService.importData(CONTEXT, importRequest(List.of(
                serialDto("SUP-002"), serialDto("SUP-001"))));

        assertThat(first.getSerialCode()).isEqualTo("SUP-001");
        assertThat(first.getVersion()).isEqualTo(5L);
        assertThat(second.getSerialCode()).isEqualTo("SUP-002");
        assertThat(second.getVersion()).isEqualTo(8L);
        verify(customRepository).claimSupplierSerials(eq(CONTEXT), anyList());
    }

    @Test
    void importDungNgayKhiPhatHienDraftDaBiRequestKhacThayDoi() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
                .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
                .serialCode("SUP-001").supplierSerialCode("SUP-001")
                .sourceType("supplier").state("DRAFT").version(3L).build();
        stubImport(List.of(serial), 1, false);
        when(customRepository.claimSupplierSerials(eq(CONTEXT), anyList()))
                .thenReturn(0);

        assertCode(
                ValidationCode.serial_validate_import_concurrent_changed,
                () -> importService.importData(
                        CONTEXT, importRequest(List.of(serialDto("SUP-001")))));

        verify(customRepository).claimSupplierSerials(eq(CONTEXT), anyList());
    }

    @Test
    void importTuChoiThieuThuaVaTrungDoCanhTranh() {
        Serial first = Serial.builder().id(501L).companyId(COMPANY_ID)
                .serialCode("SERIAL-001").supplierSerialCode("SUP-001")
                .sourceType("supplier").state("DRAFT").build();
        Serial second = Serial.builder().id(502L).companyId(COMPANY_ID)
                .serialCode("SERIAL-002").supplierSerialCode("SUP-002")
                .sourceType("supplier").state("DRAFT").build();
        stubImport(List.of(first, second), 2, false);

        assertCode(
                ValidationCode.serial_validate_import_not_enough_quantity,
                () -> importService.importData(
                        CONTEXT, importRequest(List.of(serialDto("SUP-001")))));

        stubImport(List.of(first), 1, false);
        assertCode(
                ValidationCode.serial_validate_import_too_many_quantity,
                () -> importService.importData(CONTEXT, importRequest(List.of(
                        serialDto("SUP-001"), serialDto("SUP-002")))));

        stubImport(List.of(first), 1, false);
        first.setItemId(ITEM_ID);
        first.setSourceTransactionId(TRANSACTION_ID);
        first.setSerialCode("SERIAL-001");
        when(customRepository.claimSupplierSerials(eq(CONTEXT), anyList())).thenReturn(0);
        assertCode(
                ValidationCode.serial_validate_import_concurrent_changed,
                () -> importService.importData(
                        CONTEXT, importRequest(List.of(serialDto("SUP-001")))));
    }

    @Test
    void duyetSerialNhaCungCapGiuNguyenDinhDanhVaTaoTon() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
                .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
                .serialCode("SUP-001").supplierSerialCode("SUP-001")
                .sourceType("supplier").state("DRAFT").build();
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction(1)));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(false)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        when(serialRepository.findByCompanyIdAndSourceTransactionIdInAndState(
                COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT")).thenReturn(List.of(serial));
        when(serialTransactionRepository.findByCompanyIdAndTransactionIdInAndState(
                COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT"))
                .thenReturn(List.of(history(601L, TRANSACTION_ID, 501L, "DRAFT")));
        when(customRepository.activateSerials(eq(CONTEXT), anyList())).thenReturn(1);
        when(customRepository.activateSerialTransactions(eq(CONTEXT), anyList())).thenReturn(1);

        approvalService.approve(CONTEXT, HEADER_ID);

        assertThat(serial.getSerialCode()).isEqualTo("SUP-001");
        assertThat(serial.getSourceType()).isEqualTo("supplier");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SerialInventory>> captor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).insertInventories(eq(CONTEXT), captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(inventory -> {
            assertThat(inventory.getSerialId()).isEqualTo(501L);
            assertThat(inventory.getQuantity()).isEqualByComparingTo(BigDecimal.ONE);
            assertThat(inventory.getState()).isEqualTo("AVAILABLE");
        });
    }

    @Test
    void duyetTuChoiKhiThieuMaSerialHeThong() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
                .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
                .supplierSerialCode("IMEI-001")
                .sourceType("supplier").state("DRAFT").build();
        stubApproval(serial, item(false));

        assertCode(ValidationCode.serial_validate_receipt_system_code_required,
                () -> approvalService.approve(CONTEXT, HEADER_ID));

        verify(customRepository, never()).activateSerials(eq(CONTEXT), anyList());
        verify(customRepository, never()).insertInventories(eq(CONTEXT), anyList());
    }

    @Test
    void duyetTuChoiKhiItemSupplierThieuMaNhaCungCap() {
        Serial serial = Serial.builder().id(501L).companyId(COMPANY_ID)
                .itemId(ITEM_ID).sourceTransactionId(TRANSACTION_ID)
                .serialCode("SERIAL-001")
                .sourceType("supplier").state("DRAFT").build();
        stubApproval(serial, item(false));

        assertCode(ValidationCode.serial_validate_receipt_supplier_code_required,
                () -> approvalService.approve(CONTEXT, HEADER_ID));

        verify(customRepository, never()).activateSerials(eq(CONTEXT), anyList());
        verify(customRepository, never()).insertInventories(eq(CONTEXT), anyList());
    }

    @Test
    void huyChungTuNhapXuLyNhieuSerialBangMotLanDocVaGhi() {
        InvHeaderDTO cancelHeader = new InvHeaderDTO();
        cancelHeader.setId(900L);
        cancelHeader.setRefCode("GR-001");
        InvHeader sourceHeader = InvHeader.builder().id(HEADER_ID).companyId(COMPANY_ID)
                .code("GR-001").transaction("GR").build();
        InvTransaction sourceTransaction = transaction(2);
        InvTransaction cancelTransaction = transaction(901L, 2);
        cancelTransaction.setInvHeaderId(900L);
        cancelTransaction.setRefId(TRANSACTION_ID);
        List<SerialTransaction> histories = List.of(
                history(601L, TRANSACTION_ID, 501L, "ACTIVE"),
                history(602L, TRANSACTION_ID, 502L, "ACTIVE"));
        List<SerialInventory> inventories = List.of(
                inventory(701L, 501L), inventory(702L, 502L));
        when(headerRepository.findAllByCompanyIdAndCodeIn(COMPANY_ID, Set.of("GR-001")))
                .thenReturn(List.of(sourceHeader));
        when(transactionRepository.findByCompanyIdAndInvHeaderIdIn(
                COMPANY_ID, Set.of(HEADER_ID))).thenReturn(List.of(sourceTransaction));
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdInAndState(
                COMPANY_ID, Set.of(HEADER_ID), "ACTIVE")).thenReturn(histories);
        when(serialRepository.countByCompanyIdAndIdInAndState(
                COMPANY_ID, Set.of(501L, 502L), "ACTIVE")).thenReturn(2L);
        when(transactionRepository.findByCompanyIdAndInvHeaderIdIn(
                COMPANY_ID, Set.of(900L))).thenReturn(List.of(cancelTransaction));
        when(serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                COMPANY_ID, Set.of(501L, 502L))).thenReturn(inventories);
        when(customRepository.deleteAvailableAtPositions(CONTEXT, inventories)).thenReturn(2);
        when(serialRepository.updateStateByCompanyIdAndIds(
                COMPANY_ID, Set.of(501L, 502L), "ACTIVE", "CANCELLED")).thenReturn(2);

        cancelDocumentHandler.reverse(CONTEXT, List.of(cancelHeader));

        verify(customRepository, times(1)).deleteAvailableAtPositions(CONTEXT, inventories);
        verify(serialRepository, times(1)).updateStateByCompanyIdAndIds(
                COMPANY_ID, Set.of(501L, 502L), "ACTIVE", "CANCELLED");
        verify(customRepository, times(1)).insertSerialTransactions(eq(CONTEXT), anyList());
    }

    private void stubImport(List<Serial> serials, int quantity, boolean systemSerial) {
        stubImport(serials, quantity, systemSerial, "GR");
    }

    private void stubApproval(Serial serial, ItemDTO item) {
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction(1)));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(Map.of(item.getId(), item));
        when(serialRepository.findByCompanyIdAndSourceTransactionIdInAndState(
                COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT")).thenReturn(List.of(serial));
        when(serialTransactionRepository.findByCompanyIdAndTransactionIdInAndState(
                COMPANY_ID, Set.of(TRANSACTION_ID), "DRAFT"))
                .thenReturn(List.of(history(601L, TRANSACTION_ID, 501L, "DRAFT")));
    }

    private void stubImport(
            List<Serial> serials,
            int quantity,
            boolean systemSerial,
            String transaction
    ) {
        when(headerRepository.findByCompanyIdAndId(COMPANY_ID, HEADER_ID))
                .thenReturn(Optional.of(InvHeader.builder().id(HEADER_ID)
                        .companyId(COMPANY_ID).transaction(transaction).build()));
        when(transactionRepository.findByCompanyIdAndInvHeaderId(COMPANY_ID, HEADER_ID))
                .thenReturn(Stream.of(transaction(quantity)));
        when(mdCatalog.itemsByIds(any(), eq(Set.of(ITEM_ID))))
                .thenReturn(List.of(item(systemSerial)).stream().collect(Collectors.toMap(ItemDTO::getId, item -> item)));
        List<SerialTransaction> histories = IntStream.range(0, quantity)
                .mapToObj(index -> history(
                        601L + index, TRANSACTION_ID, serials.get(index).getId(), "DRAFT"))
                .toList();
        when(serialTransactionRepository.findByCompanyIdAndHeaderIdAndState(
                COMPANY_ID, HEADER_ID, "DRAFT")).thenReturn(histories);
        when(serialRepository.findSerialsByHeaderId(COMPANY_ID, HEADER_ID)).thenReturn(serials);
        serials.forEach(serial -> {
            serial.setItemId(ITEM_ID);
            serial.setSourceTransactionId(TRANSACTION_ID);
        });
        lenient().when(serialRepository.findByCompanyIdAndNormalizedAnySerialCodeIn(
                eq(COMPANY_ID), anySet())).thenReturn(serials);
        lenient().when(customRepository.claimSupplierSerials(eq(CONTEXT), anyList()))
                .thenReturn(serials.size());
    }

    private InvTransaction transaction(int quantity) {
        return transaction(TRANSACTION_ID, quantity);
    }

    private InvTransaction transaction(Long id, int quantity) {
        return InvTransaction.builder()
                .id(id).companyId(COMPANY_ID).invHeaderId(HEADER_ID)
                .itemId(ITEM_ID).siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.valueOf(quantity)).build();
    }

    private ItemDTO item(boolean systemSerial) {
        return ItemDTO.builder().id(ITEM_ID).companyId(COMPANY_ID).code("PHONE-01")
                .serialRequired(true).serialSupplierRequired(!systemSerial)
                .build();
    }

    private SerialTransaction history(Long id, Long transactionId, Long serialId, String state) {
        return SerialTransaction.builder()
                .id(id).companyId(COMPANY_ID).headerId(HEADER_ID)
                .transactionId(transactionId).itemId(ITEM_ID).serialId(serialId)
                .siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.ONE).state(state).build();
    }

    private SerialInventory inventory(Long id, Long serialId) {
        return SerialInventory.builder()
                .id(id).companyId(COMPANY_ID).serialId(serialId).itemId(ITEM_ID)
                .siteId(10L).warehouseId(20L).locationId(30L).lotId(40L)
                .quantity(BigDecimal.ONE).state("AVAILABLE").build();
    }

    private SerialDTO serialDto(String code) {
        return SerialDTO.builder().itemCode("PHONE-01").serialCode(code).build();
    }

    private ImportSerials importRequest(List<SerialDTO> serials) {
        ImportSerials request = new ImportSerials();
        request.setHeaderId(HEADER_ID);
        request.setSerials(serials);
        return request;
    }

    private void assertCode(ValidationCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code.getCode(), exception.getCode());
    }
}
