package com.xdp.inv.service;

import com.xdp.inv.service.workflow.inv_header.InvHeaderSubmissionValidator;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.transfer.TransferV2TransactionBusiness;
import com.xdp.inv.handler.transaction.transfer.TransferAvailabilityDiagnostics;
import com.xdp.inv.integration.MasterDataService;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Đối soát beta opt-in: chỉ đọc, không gửi workflow, không ghi tồn hoặc sửa phiếu.
 */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "spring.data.jpa.repositories.enabled=false", "spring.jpa.show-sql=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("beta")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "TRANSFER_PENDING_BETA_TEST", matches = "true")
class TransferPendingPostgresBetaSmokeTest {
    private static final long CID = 665005190681088L;
    private static final long HEADER_ID = 689442292861184L;
    @Autowired
    EntityManager em;
    @Autowired
    JdbcTemplate jdbc;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {
    }

    @Test
    void submissionBlocksOldSnapshotAndResaveReallocatesAcrossAvailableLots() {
        InvHeader header = em.find(InvHeader.class, HEADER_ID);
        assertThat(header.getCompanyId()).isEqualTo(CID);
        assertThat(header.getStatus()).isEqualTo(5);
        assertThat(header.getRequestSourceType()).isEqualTo("DIRECT");
        InvTransaction tx = em.createQuery("select t from InvTransaction t where t.companyId=:cid"
                        + " and t.invHeaderId=:id", InvTransaction.class)
                .setParameter("cid", CID).setParameter("id", HEADER_ID).getSingleResult();
        LotMasterRepo lots = new JpaRepositoryFactory(em).getRepository(LotMasterRepo.class);
        LotTransactionRepo pending = new JpaRepositoryFactory(em).getRepository(LotTransactionRepo.class);
        List<LotMaster> candidates = lots.findAvailableLotsForTransferV2(CID, tx.getItemId(), tx.getUnit(),
                tx.getSiteId(), tx.getWarehouseId(), tx.getLocationId(), 1);
        assertThat(candidates).hasSize(2);
        LotMaster lot = candidates.stream().filter(candidate -> candidate.getId() == 689120094664960L)
                .findFirst().orElseThrow();
        assertThat(lot.getAvailable()).isEqualByComparingTo("50");
        List<Object[]> committed = pending.sumPendingQuantities(CID, Set.of(lot.getId()), HEADER_ID);
        assertThat(committed).hasSize(1);
        BigDecimal pendingQuantity = (BigDecimal) committed.getFirst()[1];
        assertThat(pendingQuantity).isEqualByComparingTo("30");
        assertThat(tx.getQuantity()).isEqualByComparingTo("25");
        List<Object[]> conflicts = pending.findTransferAvailabilityConflicts(CID, Set.of(lot.getId()), HEADER_ID, true);
        assertThat(conflicts).hasSize(1);
        assertThat(conflicts.getFirst()[1]).isEqualTo("ADJ-OUT_20261001_00001");
        assertThat(conflicts.getFirst()[2]).isEqualTo("ADJ-OUT");
        assertThat((BigDecimal) conflicts.getFirst()[4]).isEqualByComparingTo("30");
        assertThatThrownBy(() -> TransferAvailabilityDiagnostics.validateSubmission(
                RequestContext.of(CID, "system"), header, Map.of(lot.getId(), lot),
                Map.of(lot.getId(), pendingQuantity), Map.of(lot.getId(), tx.getQuantity()), pending))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> InvHeaderSubmissionValidator.validateAggregatedLotAvailability(
                Map.of(lot.getId(), lot), Map.of(lot.getId(), pendingQuantity),
                Map.of(lot.getId(), tx.getQuantity()))).isInstanceOf(BusinessException.class);

        assertThat(runSaveBusiness(header, tx, lots, pending, new BigDecimal("25")))
                .isEmpty();
        assertThat(runSaveBusiness(header, tx, lots, pending, new BigDecimal("20"))).isEmpty();
        assertThatCode(() -> InvHeaderSubmissionValidator.validateAggregatedLotAvailability(
                Map.of(lot.getId(), lot), Map.of(lot.getId(), pendingQuantity),
                Map.of(lot.getId(), new BigDecimal("20")))).doesNotThrowAnyException();
        // Các kiểm tra chỉ tạo DTO; phiếu và số dư trên beta vẫn giữ nguyên.
        assertThat(jdbc.queryForObject("select status from scm_inv_service.inv_header"
                + " where company_id=? and id=?", Integer.class, CID, HEADER_ID)).isEqualTo(5);
        assertThat(jdbc.queryForObject("select available from scm_inv_service.lot_master"
                + " where company_id=? and id=?", BigDecimal.class, CID, lot.getId()))
                .isEqualByComparingTo("50");
    }

    private Map<Long, List<InfoMessageDTO>> runSaveBusiness(
            InvHeader header, InvTransaction tx, LotMasterRepo lots, LotTransactionRepo pending,
            BigDecimal quantity
    ) {
        Item item = em.find(Item.class, tx.getItemId());
        Site sourceSite = em.find(Site.class, tx.getSiteId());
        Site targetSite = em.find(Site.class, tx.getToSiteId());
        Warehouse source = em.find(Warehouse.class, tx.getWarehouseId());
        Warehouse target = em.find(Warehouse.class, tx.getToWarehouseId());
        ItemDTO itemDto = new ItemDTO();
        BeanUtils.copyProperties(item, itemDto);
        SiteDTO sourceDto = new SiteDTO();
        SiteDTO targetDto = new SiteDTO();
        BeanUtils.copyProperties(sourceSite, sourceDto);
        BeanUtils.copyProperties(targetSite, targetDto);
        WarehouseDTO sourceWh = new WarehouseDTO();
        WarehouseDTO targetWh = new WarehouseDTO();
        BeanUtils.copyProperties(source, sourceWh);
        BeanUtils.copyProperties(target, targetWh);
        sourceWh.setSiteCode(sourceSite.getCode());
        targetWh.setSiteCode(targetSite.getCode());
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.setItemDTOMap(Map.of(item.getCode(), itemDto));
        Map<String, SiteDTO> sites = new HashMap<>();
        sites.put(sourceDto.getCode(), sourceDto);
        sites.put(targetDto.getCode(), targetDto);
        refs.setSiteDTOMap(sites);
        refs.setWarehouseDTOMap(Map.of(source.getCode(), sourceWh, target.getCode(), targetWh));
        BigDecimal available = jdbc.queryForObject("select sum(available) from scm_inv_service.item_warehouse"
                        + " where company_id=? and item_id=? and site_id=? and warehouse_id=?"
                        + " and location_id is not distinct from ? and unit=? and status=1",
                BigDecimal.class, CID, tx.getItemId(), tx.getSiteId(), tx.getWarehouseId(),
                tx.getLocationId(), tx.getUnit());
        refs.getItemWarehouseDTOMap().put("SOURCE", ItemWarehouseDTO.builder().itemId(tx.getItemId())
                .siteId(tx.getSiteId()).warehouseId(tx.getWarehouseId()).locationId(tx.getLocationId())
                .unit(tx.getUnit()).available(available).build());
        ItemRepo items = mock(ItemRepo.class);
        when(items.findByCompanyIdAndId(CID, item.getId())).thenReturn(Optional.of(item));
        ItemWarehouseService stocks = mock(ItemWarehouseService.class);
        when(stocks.buildItemWarehouseKey(any(), any(), any(), any(), any())).thenReturn("SOURCE");
        TransferV2TransactionBusiness business = new TransferV2TransactionBusiness(items, lots,
                mock(PackagingResolverService.class), mock(MasterDataService.class), stocks, pending);
        InvTransactionDTO row = new InvTransactionDTO();
        BeanUtils.copyProperties(tx, row);
        row.setCheckId(-1L);
        row.setQuantity(quantity);
        row.setItemCode(item.getCode());
        row.setSiteCode(sourceSite.getCode());
        row.setWarehouseCode(source.getCode());
        row.setToSiteCode(targetSite.getCode());
        row.setToWarehouseCode(target.getCode());
        Map<Long, List<InfoMessageDTO>> errors = new HashMap<>();
        business.processBusiness(RequestContext.of(CID, "system"), header,
                TransactionRequest.<InvTransactionDTO>builder().type("TRANSFER")
                        .transactions(List.of(row)).showError(true).build(), refs, errors);
        if (!errors.isEmpty()) {
            assertThat(errors.get(-1L)).extracting(InfoMessageDTO::getField).contains("quantity");
            assertThat(refs.getLotTransactionDTOMap()).isEmpty();
        } else {
            Map<Long, BigDecimal> sources = new HashMap<>();
            refs.getLotTransactionDTOMap().values().stream()
                    .filter(l -> "source".equals(l.getRefType()))
                    .forEach(l -> sources.merge(l.getLotId(), l.getQuantity(), BigDecimal::add));
            if (quantity.compareTo(new BigDecimal("25")) == 0) {
                assertThat(sources.get(689120094664960L)).isEqualByComparingTo("20");
                assertThat(sources.get(689121140021504L)).isEqualByComparingTo("5");
            }
            Map<Long, LotMaster> sourceLots = new HashMap<>();
            sources.keySet().forEach(id -> sourceLots.put(id, em.find(LotMaster.class, id)));
            Map<Long, BigDecimal> pendingByLot = new HashMap<>();
            pending.sumPendingQuantities(CID, sources.keySet(), HEADER_ID)
                    .forEach(r -> pendingByLot.put((Long) r[0], (BigDecimal) r[1]));
            assertThatCode(() -> InvHeaderSubmissionValidator.validateAggregatedLotAvailability(
                    sourceLots, pendingByLot, sources)).doesNotThrowAnyException();
        }
        return errors;
    }
}
