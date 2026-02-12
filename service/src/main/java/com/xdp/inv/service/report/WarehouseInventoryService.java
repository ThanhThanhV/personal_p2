package com.xdp.inv.service.report;

import com.xdp.inv.dto.request.TransactionRequest;
import com.xdp.inv.dto.response.TransactionResponse;
import com.xdp.inv.dto.search.InventoryReportFilter;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Summary;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.*;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collector;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseInventoryService {
    private final InvHeaderRepo invHeaderRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final SiteRepo siteRepo;
    private final UnitSharedService unitSharedService;


    /**
     * Lấy báo cáo tồn kho xử lý hoàn toàn bằng Java
     */
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    /* ===================== MAIN ===================== */

    public List<TransactionResponse> report(Long companyId, InventoryReportFilter search){
        if (search.getReportMonth() == null) {
            search.setReportMonth(LocalDate.now().withDayOfYear(1));
        }
        List<TransactionRequest> all = loadAll(companyId);
        Map<Key, Summary> openingStock =
                calcOpeningStock(all, search.getReportMonth());

        Map<GroupKey, Summary> duringPeriod =
                calcDuringPeriod(all, search.getReportMonth());

        /* load master */
        Set<Long> itemIds = duringPeriod.keySet().stream().map(k->k.itemId).collect(Collectors.toSet());
        Set<Long> siteIds = duringPeriod.keySet().stream().map(k->k.siteId).collect(Collectors.toSet());
        Set<Long> whIds   = duringPeriod.keySet().stream().map(k->k.warehouseId).collect(Collectors.toSet());

        MasterData md = loadMaster(itemIds, siteIds, whIds, companyId);

        return buildResult(duringPeriod, openingStock, md);
    }

    /* ================= LOAD ALL ================= */

    private List<TransactionRequest> loadAll(Long companyId){

        return Stream.of(
                        invHeaderRepo.loadInbound(companyId),
                        invHeaderRepo.loadOutboundAlert(companyId),
                        invHeaderRepo.loadOtherOutbound(companyId),
                        invHeaderRepo.loadAdjustment(companyId),
                        invHeaderRepo.loadTransfer(companyId),
                        invHeaderRepo.loadLotSplit(companyId),
                        invHeaderRepo.loadStockTakeAdjustment(companyId),
                        invHeaderRepo.loadTransferMerge(companyId)
                )
                .flatMap(List::stream)
                .map(this::map)
                .toList();
    }

    private TransactionRequest map(Object[] o){
        return TransactionRequest.builder()
                .itemId(((Number)o[0]).longValue())
                .maGd((String)o[1])
                .soCt((String)o[2])
                .transDate(((Timestamp)o[3]).toLocalDateTime())
                .lotId(o[4]!=null?((Number)o[4]).longValue():null)
                .siteId(((Number)o[5]).longValue())
                .warehouseId(((Number)o[6]).longValue())
                .quantity(o[7]!=null?new BigDecimal(o[7].toString()):ZERO)
                .unitCost(o[8]!=null?new BigDecimal(o[8].toString()):ZERO)
                .amount(o[9]!=null?new BigDecimal(o[9].toString()):ZERO)
                .transactionType((String)o[10])
                .build();
    }

    /* ================= TON DAU ================= */

    private Map<Key, Summary> calcOpeningStock(List<TransactionRequest> all, LocalDate start){

        return all.stream()
                .filter(x -> x.getTransDate().toLocalDate().isBefore(start))
                .collect(Collectors.groupingBy(
                        x -> new Key(x.getItemId(), x.getSiteId(), x.getWarehouseId()),
                        Collector.of(Summary::new, Summary::add, Summary::merge)
                ));
    }

    /* ================= TRONG KY ================= */

    private Map<GroupKey, Summary> calcDuringPeriod(List<TransactionRequest> all, LocalDate start){

        return all.stream()
                .filter(x -> !x.getTransDate().toLocalDate().isBefore(start))
                .collect(Collectors.groupingBy(
                        x -> new GroupKey(
                                x.getItemId(),
                                x.getSiteId(),
                                x.getWarehouseId(),
                                YearMonth.from(x.getTransDate())
                        ),
                        Collector.of(Summary::new, Summary::add, Summary::merge)
                ));
    }

    /* ================= MASTER ================= */

    private MasterData loadMaster(Set<Long> itemIds,
                                  Set<Long> siteIds,
                                  Set<Long> warehouseIds,
                                  Long companyId){

        Map<Long, Item> items =
                itemRepo.findAllByIdInAndCompanyId(itemIds, companyId)
                        .stream().collect(Collectors.toMap(Item::getId, x->x));

        Map<Long, Site> sites =
                siteRepo.findAllByIdInAndCompanyId(siteIds, companyId)
                        .stream().collect(Collectors.toMap(Site::getId, x->x));

        Map<Long, Warehouse> warehouses =
                warehouseRepo.findAllByIdInAndCompanyId(warehouseIds, companyId)
                        .stream().collect(Collectors.toMap(Warehouse::getId, x->x));

        List<UnitInfo> unitInfos =
                unitSharedService.getAllUnitInfoByCompany(companyId, null, 1);

        Map<String,String> units =
                unitInfos.stream()
                        .collect(Collectors.toMap(
                                UnitInfo::getCode,
                                UnitInfo::getName
                        ));

        return new MasterData(items, sites, warehouses, units);
    }

    /* ================= BUILD RESULT ================= */

    private List<TransactionResponse> buildResult(
            Map<GroupKey, Summary> duringPeriod,
            Map<Key, Summary> openingStock,
            MasterData md
    ){

        List<TransactionResponse> list = new ArrayList<>();

        for(var e : duringPeriod.entrySet()){

            GroupKey gk = e.getKey();
            Summary tk = e.getValue();

            Key key = new Key(gk.itemId, gk.siteId, gk.warehouseId);
            Summary dau = openingStock.getOrDefault(key,new Summary());

            BigDecimal openingStockSl = dau.ton();

            BigDecimal inboundDuringPeriod =
                    tk.inbound.add(tk.increase).add(tk.TransferIn).add(tk.LotCreated).add(tk.MergedLotIncreased);

            BigDecimal outboundDuringPeriod =
                    tk.outbound.add(tk.decrease).add(tk.TransferOut).add(tk.LotReduced).add(tk.MergedLotReduced);

            BigDecimal endingInventory = openingStockSl.add(inboundDuringPeriod).subtract(outboundDuringPeriod);

            Item item = md.items().get(gk.itemId);
            Site site = md.sites().get(gk.siteId);
            Warehouse wh = md.warehouses().get(gk.warehouseId);

            String unitName = item!=null
                    ? md.units().get(item.getUnit())
                    : null;

            list.add(new TransactionResponse(
                    gk.itemId,
                    item!=null?item.getCode():null,
                    item!=null?item.getName():null,
                    unitName,

                    gk.siteId,
                    site!=null?site.getName():null,

                    gk.warehouseId,
                    wh!=null?wh.getName():null,

                    gk.period.toString(),
                    openingStockSl,
                    inboundDuringPeriod,
                    outboundDuringPeriod,
                    endingInventory
            ));
        }

        return list;
    }

    /* ================= RECORD ================= */

    record Key(Long itemId, Long siteId, Long warehouseId){}
    record GroupKey(Long itemId, Long siteId, Long warehouseId, YearMonth period){}
    record MasterData(
            Map<Long, Item> items,
            Map<Long, Site> sites,
            Map<Long, Warehouse> warehouses,
            Map<String,String> units
    ){}



}
