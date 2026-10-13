package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.dto.request.ItemExchangeRequest;
import com.xdp.inv.model.Item;
import com.xdp.inv.service.ItemExchangeService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import org.redisson.api.RedissonClient;
import org.redisson.api.RLock;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;
import java.util.Map;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:exchange_batch_lock;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service_h2",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-only", "spring.flyway.enabled=false",
        "spring.data.jpa.repositories.enabled=false", "spring.jpa.properties.hibernate.default_schema=scm_inv_service_h2",
        "nspace.item-exchange.bidirectional-enabled=true", "nspace.item-exchange.use-companies[0]=7", "TZ=Asia/Ho_Chi_Minh"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(initializers = ItemExchangeRedisLockJpaTest.H2OnlyInitializer.class)
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class ItemExchangeRedisLockJpaTest {
    static class H2OnlyInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            var environment = context.getEnvironment();
            String url = environment.getProperty("spring.datasource.url", "");
            String driver = environment.getProperty("spring.datasource.driver-class-name", "");
            String schema = environment.getProperty("spring.jpa.properties.hibernate.default_schema", "");
            String ddl = environment.getProperty("spring.jpa.hibernate.ddl-auto", "");
            if (!url.startsWith("jdbc:h2:mem:exchange_batch_lock;")
                    || !"org.h2.Driver".equals(driver)
                    || !"scm_inv_service_h2".equals(schema)
                    || !"create-only".equals(ddl)) {
                throw new IllegalStateException("ItemExchangeRedisLockJpaTest requires isolated H2 and create-only schema");
            }
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @org.springframework.boot.context.properties.EnableConfigurationProperties(com.xdp.inv.config.ScmProperties.class)
    @Import(ItemExchangeService.class)
    static class TestApplication {
        @Bean RedisLockService redisLocks(RedissonClient client) { return new RedisLockService(client); }
        @Bean LotMasterRepo lotMasterRepo(EntityManager em) { return new JpaRepositoryFactory(em).getRepository(LotMasterRepo.class); }
        @Bean ItemExchangeRepo exchanges(EntityManager em) { return new JpaRepositoryFactory(em).getRepository(ItemExchangeRepo.class); }
        @Bean ItemExchangeHistoryRepo history(EntityManager em) { return new JpaRepositoryFactory(em).getRepository(ItemExchangeHistoryRepo.class); }
    }
    @Autowired EntityManager em;
    @Autowired ItemExchangeRepo exchanges;
    @Autowired LotMasterRepo lotMasterRepo;
    @Autowired ItemExchangeService service;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean ItemExchangeHistoryRepo history;
    @MockitoBean ItemClient itemClient;
    @MockitoBean UnitSharedService units;
    @MockitoBean RedissonClient redissonClient;
    private final Map<String, RLock> locks = new HashMap<>();
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @BeforeEach void configureUnits() throws Exception {
        when(redissonClient.getLock(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            RLock lock = locks.get(key);
            if (lock == null) {
                lock = mock(RLock.class);
                when(lock.tryLock(2, TimeUnit.SECONDS)).thenReturn(true);
                when(lock.isHeldByCurrentThread()).thenReturn(true);
                locks.put(key, lock);
            }
            return lock;
        });
        when(units.getUnitByCompany(anyLong())).thenReturn(Map.of(
                "EA", mock(UnitInfo.class), "BOX", mock(UnitInfo.class),
                "PACK", mock(UnitInfo.class), "KG", mock(UnitInfo.class),
                "CAI", mock(UnitInfo.class), "KH", mock(UnitInfo.class)));
    }
    @Test void batchIdentityReadReturnsSortedTenantScopedIdsWithoutDatabaseLock() {
        em.persist(item(20L, 7L));
        em.persist(item(10L, 7L));
        em.persist(item(30L, 8L));
        em.flush();
        assertThat(exchanges.findItemLockIdentities(7L, Set.of(30L, 20L, 10L)))
                .extracting(com.xdp.inv.dto.projection.ItemLockIdentity::getId)
                .containsExactly(10L, 20L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void inconsistentReverseRollsBackPersistedExchangeAndHistory() {
        var transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            em.persist(item(40L, 7L));
            em.persist(com.xdp.inv.model.ItemExchange.builder()
                    .id(4000L).companyId(7L).itemId(40L)
                    .fromUnit("EA").toUnit("EA").rate(BigDecimal.ONE)
                    .wholeQuantityOnly(true).lock(true).status(1).build());
        });
        var context = RequestContext.of(7L, "test");
        when(itemClient.getById(context, 40L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(40L).code("ITEM40").unit("EA").serialRequired(false).build()));
        transaction.executeWithoutResult(status -> {
            service.create(context, rule("BOX", "EA", "10"));
            // Service da return nhung outer transaction chua commit: Redis phai van giu khoa.
            locks.values().forEach(lock -> verify(lock, never()).unlock());
        });
        assertThat(locks).containsOnlyKeys("lock:item:company:7:code:ITEM40", "lock:item:company:7:id:40");
        locks.values().forEach(lock -> verify(lock, times(1)).unlock());
        assertThatThrownBy(() -> service.create(context, rule("EA", "BOX", "0.2")))
                .isInstanceOf(BusinessException.class);
        // Lan hai rollback: cung tap Redis key phai duoc nha, row/history sai khong ton tai.
        locks.values().forEach(lock -> verify(lock, times(2)).unlock());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scm_inv_service_h2.item_exchange WHERE company_id=7 AND item_id=40", Long.class))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scm_inv_service_h2.item_exchange_history WHERE company_id=7 AND item_id=40", Long.class))
                .isEqualTo(1L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void disconnectedCreateRollsBackExchangeAndHistory() {
        var transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            Item entity = item(45L, 7L);
            entity.setUnit("KG");
            em.persist(entity);
            em.persist(com.xdp.inv.model.ItemExchange.builder()
                    .id(4500L).companyId(7L).itemId(45L)
                    .fromUnit("KG").toUnit("KG").rate(BigDecimal.ONE)
                    .wholeQuantityOnly(true).lock(true).status(1).build());
        });
        var context = RequestContext.of(7L, "test");
        when(itemClient.getById(context, 45L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(45L).code("ITEM45").unit("KG")
                        .serialRequired(false).build()));

        ItemExchangeRequest request = ItemExchangeRequest.builder()
                .itemId(45L).fromUnit("CAI").toUnit("KH")
                .rate(new BigDecimal("2")).wholeQuantityOnly(true).build();
        assertThatThrownBy(() -> service.create(context, request))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo("6528"));

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM scm_inv_service_h2.item_exchange WHERE company_id=7 AND item_id=45",
                Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM scm_inv_service_h2.item_exchange_history WHERE company_id=7 AND item_id=45",
                Long.class)).isZero();
        locks.values().forEach(lock -> verify(lock, times(1)).unlock());
    }
    @Test void configurationAndHistoryPagesIncludeDisabledRulesAndIsolateTenants() {
        var now = java.time.Instant.parse("2026-09-18T00:00:00Z");
        for (long id : new long[]{201L, 202L, 203L}) {
            em.persist(com.xdp.inv.model.ItemExchange.builder().id(id).companyId(id == 203L ? 8L : 7L)
                    .itemId(50L).fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN)
                    .wholeQuantityOnly(true).lock(false).status(id == 202L ? 0 : 1).build());
            em.persist(com.xdp.inv.model.ItemExchangeHistory.builder().id(id + 1000).companyId(id == 203L ? 8L : 7L)
                    .itemExchangeId(201L).itemId(50L).fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN)
                    .wholeQuantityOnly(true).lock(false).status(1).createDate(now).createBy("tester")
                    .changeSource(com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemExchangeHistorySource.UI_API.name()).build());
        }
        em.flush();
        var context = RequestContext.of(7L, "tester");
        var all = service.findConfigurationPage(context, 50L, null, 0, 1);
        assertThat(all.getTotalElements()).isEqualTo(2);
        assertThat(all.getContent()).extracting(com.xdp.scm_inv.sdk.dto.ItemExchangeDTO::getId).containsExactly(202L);
        assertThat(service.findConfigurationPage(context, 50L, 1, 0, 20).getContent())
                .extracting(com.xdp.scm_inv.sdk.dto.ItemExchangeDTO::getId).containsExactly(201L);
        assertThat(service.findConfigurationPage(context, 50L, 0, 0, 20).getContent())
                .extracting(com.xdp.scm_inv.sdk.dto.ItemExchangeDTO::getId).containsExactly(202L);
        var snapshots = service.searchHistory(context, 201L, org.springframework.data.domain.PageRequest.of(0, 1));
        assertThat(snapshots.getTotalElements()).isEqualTo(2);
        assertThat(snapshots.getContent()).extracting(com.xdp.inv.dto.response.ItemExchangeHistoryResponse::id)
                .containsExactly(1202L);
        assertThat(service.searchHistory(context, 201L, org.springframework.data.domain.PageRequest.of(1, 1)).getContent())
                .extracting(com.xdp.inv.dto.response.ItemExchangeHistoryResponse::id).containsExactly(1201L);
        assertThat(service.searchHistory(RequestContext.of(9L, "tester"), 201L, org.springframework.data.domain.PageRequest.of(0, 20)).getContent()).isEmpty();
    }
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void atomicGraphReplacementValidatesFinalStateAndRollsBackMidWriteFailure() {
        var tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> em.persist(item(60L, 7L)));
        var context = RequestContext.of(7L, "test");
        when(itemClient.getById(context, 60L)).thenReturn(java.util.Optional.of(
                ItemDTO.builder().id(60L).companyId(7L).code("ITEM60").unit("EA").serialRequired(false).build()));
        var initial = service.replaceConfiguration(context, 60L, graphRules("4", "6", "24"));
        var directId = initial.stream().filter(e -> "BOX".equals(e.getFromUnit()) && "EA".equals(e.getToUnit()))
                .findFirst().orElseThrow().getId();
        var single = ItemExchangeRequest.builder().itemId(60L).fromUnit("BOX").toUnit("EA")
                .rate(new BigDecimal("30")).wholeQuantityOnly(true).build();
        assertThatThrownBy(() -> service.update(context, directId, single)).isInstanceOf(BusinessException.class);
        // BOX->PACK và BOX->EA đổi cùng lúc: trạng thái cuối 5*6=30 hợp lệ.
        service.replaceConfiguration(context, 60L, graphRules("5", "6", "30"));
        assertThat(historyCount(60L)).isEqualTo(6L);
        assertThatThrownBy(() -> service.replaceConfiguration(context, 60L, graphRules("5", "6", "31")))
                .isInstanceOf(BusinessException.class);
        assertThat(historyCount(60L)).isEqualTo(6L);
        doThrow(new IllegalStateException("injected mid-write failure")).when(history)
                .save(argThat((com.xdp.inv.model.ItemExchangeHistory h) -> "PACK".equals(h.getFromUnit())));
        try {
            assertThatThrownBy(() -> service.replaceConfiguration(context, 60L, graphRules("5", "7", "35")))
                    .isInstanceOf(IllegalStateException.class);
        } finally { reset(history); }
        assertThat(historyCount(60L)).isEqualTo(6L);
        assertThat(jdbc.queryForObject("SELECT rate FROM scm_inv_service_h2.item_exchange WHERE company_id=7 AND item_id=60 AND from_unit='BOX' AND to_unit='EA'", BigDecimal.class))
                .isEqualByComparingTo("30");
        assertThat(jdbc.queryForObject("SELECT rate FROM scm_inv_service_h2.item_exchange WHERE company_id=7 AND item_id=60 AND from_unit='PACK' AND to_unit='EA'", BigDecimal.class))
                .isEqualByComparingTo("6");
    }
    @Test void lotStatisticsProjectionReturnsStringCodeAndRealIdsWithTenantScope() {
        em.persist(com.xdp.inv.model.Item.builder().id(70L).companyId(137L).code("ITEM-ALPHA")
                .unit("EA").status(1).build());
        em.persist(com.xdp.inv.model.Site.builder().id(71L).companyId(137L).code("SITE137").status(1).build());
        em.persist(com.xdp.inv.model.Warehouse.builder().id(72L).companyId(137L).siteId(71L).code("WH137").status(1).build());
        em.persist(com.xdp.inv.model.WarehouseLocation.builder().id(73L).companyId(137L).warehouseId(72L)
                .code("LOC137").pathCode("ZONE/LOC137").status(1).build());
        em.persist(com.xdp.inv.model.LotMaster.builder().id(74L).companyId(137L).itemId(70L).siteId(71L)
                .warehouseId(72L).locationId(73L).locationType("STORAGE").unit("EA").available(BigDecimal.TEN)
                .unitCost(BigDecimal.ONE).type("AUTO").transType("GR").status(1).build());
        em.flush();
        try (var rows = lotMasterRepo.getAllLotActiveByCode(137L, "SITE137", "WH137")) {
            var row = rows.findFirst().orElseThrow();
            assertThat(row.getItemCode()).isEqualTo("ITEM-ALPHA");
            assertThat(row.getItemId()).isEqualTo(70L);
            assertThat(row.getSiteId()).isEqualTo(71L);
            assertThat(row.getWarehouseId()).isEqualTo(72L);
            assertThat(row.getLocationId()).isEqualTo(73L);
            assertThat(row.getLocationPath()).isEqualTo("ZONE/LOC137");
            assertThat(row.getTransType()).isEqualTo("GR");
        }
        try (var rows = lotMasterRepo.getAllLotActiveByCode(138L, "SITE137", "WH137")) { assertThat(rows.count()).isZero(); }
    }
    private long historyCount(long itemId) {
        return jdbc.queryForObject("SELECT count(*) FROM scm_inv_service_h2.item_exchange_history WHERE company_id=7 AND item_id=?", Long.class, itemId);
    }
    private static java.util.List<ItemExchangeRequest> graphRules(String boxPack, String packEa, String boxEa) {
        return java.util.List.of(edge("BOX", "PACK", boxPack), edge("PACK", "EA", packEa), edge("BOX", "EA", boxEa));
    }
    private static ItemExchangeRequest edge(String from, String to, String rate) {
        return ItemExchangeRequest.builder().fromUnit(from).toUnit(to).rate(new BigDecimal(rate))
                .wholeQuantityOnly(true).lock(false).build();
    }
    private static Item item(long id, long companyId) {
        return Item.builder().id(id).companyId(companyId).code("ITEM" + id).unit("EA").status(1).build();
    }
    private static ItemExchangeRequest rule(String from, String to, String rate) {
        return ItemExchangeRequest.builder().itemId(40L).fromUnit(from).toUnit(to)
                .rate(new BigDecimal(rate)).wholeQuantityOnly(true).build();
    }
}
