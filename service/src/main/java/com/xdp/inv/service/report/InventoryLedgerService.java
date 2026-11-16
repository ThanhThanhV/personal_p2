package com.xdp.inv.service.report;

import com.xdp.inv.dto.md.AccountDTO;
import com.xdp.inv.dto.report.response.InventoryByAccountResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.utils.RowMapperUtils;
import com.xdp.inv.utils.helper.ConfigUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.UnitSharedService;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Deprecated(forRemoval = true)
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryLedgerService {

    private final MdInventoryCatalog mdCatalog;

    final InvHeaderRepo invHeaderRepo;

    final LotMasterRepo lotMasterRepo;
    final ExecuteErpMdService executeErpMdService;
    final UnitSharedService unitSharedService;
    final ConfigService configService;

    Map<String, AccountDTO> accountMap; // lưu để lấy tên tài khoản

    // =====================================================
    // ENTRY POINT
    // =====================================================
    @Transactional(readOnly = true)
    public List<InventoryByAccountResponse> getReport(Long companyId, String uid) {

        // 1. Load dữ liệu gốc (giống CTE giao_dich)
        MdInventoryCatalog.CatalogReferences references = mdCatalog.references(RequestContext.of(companyId, "system"),
                invHeaderRepo.findLegacyReportDimensions(companyId));
        List<InventoryByAccountResponse> rawList = loadAll(companyId, references);
        if (rawList.isEmpty())
            return List.of();

        // 2. Gắn thông tin master (item, lot, site, warehouse, unit)
        enrichMaster(companyId, rawList, uid, references);

        // 3. Xây dựng map tài khoản theo nhóm (item_id, ma_gd, lot_id)
        // Map<String, AccountSum> accMap = buildAccountMapByGroup(rawList);

        // 4. Xây dựng danh sách các tài khoản trong mỗi nhóm
        // Map<String, Set<String>> groupAccounts = buildGroupAccounts(rawList);

        // 5. Tạo các dòng mở rộng (mỗi dòng raw ghép với mọi tài khoản trong nhóm)
        // List<InventoryByAccountResponse> expandedRows = expandRowsByGroup(rawList, groupAccounts, accMap);

        // 6. Gom nhóm theo 11 cột (giống GROUP BY cuối cùng)
        // Map<GroupKey, InventoryByAccountResponse> grouped = groupByDisplayColumns(expandedRows);

        // 7. Sắp xếp và trả về
        // List<InventoryByAccountResponse> result = new ArrayList<>(grouped.values());

        return sort(rawList);
    }

    // =====================================================
    // LOAD UNION ALL (đã sửa transfer và adjustment)
    // =====================================================
    private List<InventoryByAccountResponse> loadAll(Long cid, MdInventoryCatalog.CatalogReferences references) {
        Set<Long> averageItemIds = mdCatalog.averageCostItemIds(references.getItems().values());
        Set<Long> otherItemIds = mdCatalog.otherCostItemIds(references.getItems().values());
        List<InventoryByAccountResponse> list = new ArrayList<>();
        list.addAll(map(invHeaderRepo.inbound(cid), references));
        list.addAll(map(invHeaderRepo.outboundAvg(cid, averageItemIds), references));
        list.addAll(map(invHeaderRepo.outboundOther(cid, otherItemIds), references));
        list.addAll(map(invHeaderRepo.adjustment(cid), references));      // đã bỏ NOT EXISTS
        list.addAll(map(invHeaderRepo.transfer(cid), references));        // đã LEFT JOIN
        list.addAll(map(invHeaderRepo.splitLot(cid), references));
        list.addAll(map(invHeaderRepo.stockTakeAdjust(cid), references));
        list.addAll(map(invHeaderRepo.mergeLot(cid), references));
        return list;
    }

    private List<InventoryByAccountResponse> map(List<Object[]> rows, MdInventoryCatalog.CatalogReferences references) {
        return rows.stream().map(row -> mapRow(row, references)).toList();
    }

    private InventoryByAccountResponse mapRow(Object[] r, MdInventoryCatalog.CatalogReferences references) {
        InventoryByAccountResponse d = new InventoryByAccountResponse();

        ItemDTO item = references.getItems().get(RowMapperUtils.getLong(r, 0));
        SiteDTO site = references.getSites().get(RowMapperUtils.getLong(r, 5));
        WarehouseDTO warehouse = references.getWarehouses().get(RowMapperUtils.getLong(r, 6));
        d.setItemCode(item == null ? null : item.getCode());
        d.setTransactionCode(RowMapperUtils.getString(r, 1));
        d.setDocumentNumber(RowMapperUtils.getString(r, 2));
        d.setTransDate(RowMapperUtils.getDateTime(r, 3));
        d.setLotCode(RowMapperUtils.getString(r, 4));
        d.setSiteCode(site == null ? null : site.getCode());
        d.setWarehouseCode(warehouse == null ? null : warehouse.getCode());
        d.setQuantity(RowMapperUtils.getBigDecimal(r, 7));
        d.setUnitCost(RowMapperUtils.getBigDecimal(r, 8));
        d.setAmount(RowMapperUtils.getBigDecimal(r, 9));
        d.setTransactionType(RowMapperUtils.getString(r, 10));
        d.setCredit(RowMapperUtils.getString(r, 11));
        d.setDebit(RowMapperUtils.getString(r, 12));
        d.setCanceled(RowMapperUtils.getBoolean(r, 13));
        d.setRefCode(RowMapperUtils.getString(r, 14));
        d.setRefType(RowMapperUtils.getString(r, 15));

        return d;
    }

    private Object get(Object[] r, int i) {
        return i < r.length ? r[i] : null;
    }

    private Long toLong(Object[] r, int i) {
        return toLong(get(r, i));
    }

    private String toStr(Object[] r, int i) {
        return toStr(get(r, i));
    }

    private Boolean toBool(Object[] r, int i) {
        Object v = get(r, i);
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;
        String s = v.toString().toLowerCase();
        return s.equals("true") || s.equals("1") || s.equals("yes");
    }

    private BigDecimal toBig(Object[] r, int i) {
        return toBig(get(r, i));
    }

    private LocalDateTime toDateTime(Object[] r, int i) {
        return toDateTime(get(r, i));
    }

    // =====================================================
    // ENRICH MASTER DATA
    // =====================================================
    private void enrichMaster(Long cid, List<InventoryByAccountResponse> list, String uid,
                              MdInventoryCatalog.CatalogReferences references) {
        Set<String> lotCodes = list.stream().map(InventoryByAccountResponse::getLotCode).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<String, ItemDTO> itemMap = references.getItems().values()
                .stream().collect(Collectors.toMap(ItemDTO::getCode, x -> x, (a, b) -> a));

        Map<String, LotMaster> lotMap;
        try (Stream<LotMaster> lStream = lotMasterRepo.findByCompanyIdAndCodeIn(cid, lotCodes)) {
            lotMap = lStream.collect(Collectors.toMap(LotMaster::getCode, x -> x, (a, b) -> a));
        }

        Map<String, SiteDTO> siteMap = references.getSites().values().stream()
                .collect(Collectors.toMap(SiteDTO::getCode, x -> x, (a, b) -> a));
        Map<String, WarehouseDTO> whMap = references.getWarehouses().values().stream()
                .collect(Collectors.toMap(WarehouseDTO::getCode, x -> x, (a, b) -> a));

        // Lưu accountMap để dùng sau
        accountMap = executeErpMdService.getAllErpAccountByCompany(cid, uid)
                .stream()
                .collect(Collectors.toMap(AccountDTO::getCode, x -> x, (a, b) -> a));

        Map<String, UnitInfo> unitMap = unitSharedService
                .getAllUnitInfoByCompany(cid, "all", 1)
                .stream()
                .collect(Collectors.toMap(
                        UnitInfo::getCode,
                        Function.identity(),
                        (existing, replacement) -> existing
                ));

        int scale = configService.getScale(cid);
        int exScale = configService.getExScale(cid);

        for (InventoryByAccountResponse r : list) {
            ItemDTO item = itemMap.get(r.getItemCode());
            if (item != null) {
                r.setItemCode(item.getCode());
                r.setItemName(item.getName());
                UnitInfo u = unitMap.get(item.getUnit());
                if (u != null) r.setUnitName(u.getName());
            }
            LotMaster lot = lotMap.get(r.getLotCode());
            if (lot != null) r.setLotCode(lot.getCode());
            SiteDTO s = siteMap.get(r.getSiteCode());
            if (s != null) r.setSiteName(s.getName());
            WarehouseDTO w = whMap.get(r.getWarehouseCode());
            if (w != null) r.setWarehouseName(w.getName());

            // Debit
            if (r.getDebit() != null) {
                AccountDTO acc = accountMap.get(r.getDebit());
                if (acc != null) {
                    r.setDebitName(acc.getCode() + " - " + acc.getName());
                } else {
                    r.setDebitName(r.getDebit()); // fallback
                }
            }

            // Credit
            if (r.getCredit() != null) {
                AccountDTO acc = accountMap.get(r.getCredit());
                if (acc != null) {
                    r.setCreditName(acc.getCode() + " - " + acc.getName());
                } else {
                    r.setCreditName(r.getCredit()); // fallback
                }
            }

            // scale value
            r.setQuantity(ConfigUtils.scale(r.getQuantity(), exScale));
            r.setUnitCost(ConfigUtils.scale(r.getUnitCost(), scale));
            r.setAmount(ConfigUtils.scale(r.getAmount(), scale));
            r.setDebitAmount(ConfigUtils.scale(r.getDebitAmount(), scale));
            r.setCreditAmount(ConfigUtils.scale(r.getCreditAmount(), scale));
        }
    }

    // =====================================================
    // XÂY DỰNG MAP TÀI KHOẢN THEO NHÓM (item_id, ma_gd, lot_id)
    // =====================================================
    /*private Map<String, AccountSum> buildAccountMapByGroup(List<InventoryByAccountResponse> list) {
        Map<String, AccountSum> map = new HashMap<>();
        for (InventoryByAccountResponse r : list) {
            if (r.getCredit() != null) {
                String key = r.getItemCode() + "|" + r.getTransactionCode() + "|" + r.getLotCode() + "|" + r.getCredit();
                map.computeIfAbsent(key, k -> new AccountSum()).addCreditAmount(r.getThanhTien()); // creditAmount
            }
            if (r.getDebit() != null) {
                String key = r.getItemCode() + "|" + r.getTransactionCode() + "|" + r.getLotCode() + "|" + r.getDebit();
                map.computeIfAbsent(key, k -> new AccountSum()).addDebitAmount(r.getThanhTien()); // debitAmount
            }
        }
        return map;
    }*/

    /*private Map<String, AccountSum> buildAccountMapByGroup(List<InventoryByAccountResponse> list) {
        Map<String, AccountSum> map = new HashMap<>();

        for (InventoryByAccountResponse r : list) {
            String groupKey = buildGroupKey(r);

            BigDecimal amount = safe(r.getAmount());

            // Credit
            if (r.getCredit() != null) {
                String key = groupKey + "|" + r.getCredit();

                map.computeIfAbsent(key, k -> new AccountSum())
                        .addCreditAmount(amount);
            }

            // Debit
            if (r.getDebit() != null) {
                String key = groupKey + "|" + r.getDebit();

                map.computeIfAbsent(key, k -> new AccountSum())
                        .addDebitAmount(amount);
            }
        }

        return map;
    }*/

    // =====================================================
    // XÂY DỰNG DANH SÁCH CÁC TÀI KHOẢN TRONG MỖI NHÓM
    // =====================================================
    private Map<String, Set<String>> buildGroupAccounts(List<InventoryByAccountResponse> list) {
        Map<String, Set<String>> groupAccounts = new HashMap<>();
        for (InventoryByAccountResponse r : list) {
            String groupKey = r.getItemCode() + "|" + r.getTransactionCode() + "|" + r.getLotCode();
            Set<String> accounts = groupAccounts.computeIfAbsent(groupKey, k -> new HashSet<>());
            if (r.getCredit() != null) accounts.add(r.getCredit());
            if (r.getDebit() != null) accounts.add(r.getDebit());
        }
        return groupAccounts;
    }

    /*private Map<String, Set<String>> buildGroupAccounts(List<InventoryByAccountResponse> list) {
        Map<String, Set<String>> groupAccounts = new HashMap<>();

        for (InventoryByAccountResponse r : list) {
            String groupKey = buildGroupKey(r);

            Set<String> accounts = groupAccounts.computeIfAbsent(
                    groupKey, k -> new LinkedHashSet<>()
            );

            if (r.getDebit() != null) {
                accounts.add(r.getDebit());
            }

            if (r.getCredit() != null) {
                accounts.add(r.getCredit());
            }
        }

        return groupAccounts;
    }*/

    // =====================================================
    // MỞ RỘNG DÒNG: mỗi dòng raw ghép với mọi tài khoản trong nhóm
    // =====================================================
    /*private List<InventoryByAccountResponse> expandRows(List<InventoryByAccountResponse> rawList,
                                                        Map<String, Set<String>> groupAccounts,
                                                        Map<String, AccountSum> accMap) {
        List<InventoryByAccountResponse> expanded = new ArrayList<>();
        for (InventoryByAccountResponse r : rawList) {
            String groupKey = r.getItemCode() + "|" + r.getTransactionCode() + "|" + r.getLotCode();
            Set<String> accounts = groupAccounts.get(groupKey);
            if (accounts != null && !accounts.isEmpty()) {
                for (String acc : accounts) {
                    String accKey = groupKey + "|" + acc;
                    AccountSum sum = accMap.getOrDefault(accKey, new AccountSum());
                    expanded.add(createAccountRow(r, acc, sum));
                }
            } else {
                // Dòng không có tài khoản
                InventoryByAccountResponse noAccountRow = new InventoryByAccountResponse();
                BeanUtils.copyProperties(r, noAccountRow, "ghiNo", "ghiCo", "accountName");
                noAccountRow.setDebitAmount(BigDecimal.ZERO.abs());
                noAccountRow.setCreditAmount(BigDecimal.ZERO.abs());
                noAccountRow.setAccountName(null);
                expanded.add(noAccountRow);
            }
        }
        return expanded;
    }*/

    /*private List<InventoryByAccountResponse> expandRowsByGroup(
            List<InventoryByAccountResponse> rawList,
            Map<String, Set<String>> groupAccounts,
            Map<String, AccountSum> accMap
    ) {
        // 1. Lấy 1 dòng đại diện cho mỗi group
        Map<String, InventoryByAccountResponse> groupBase = new HashMap<>();

        for (InventoryByAccountResponse r : rawList) {
            String groupKey = buildGroupKey(r);
            groupBase.putIfAbsent(groupKey, r);
        }

        // 2. Expand theo group × account
        List<InventoryByAccountResponse> result = new ArrayList<>();

        for (Map.Entry<String, Set<String>> entry : groupAccounts.entrySet()) {
            String groupKey = entry.getKey();
            InventoryByAccountResponse base = groupBase.get(groupKey);

            if (base == null) continue;

            if (base.getTransactionCode().equalsIgnoreCase("GI-OTHER_20260329_00346")) {
                System.out.println("Debug groupKey: " + groupKey);
            }

            for (String acc : entry.getValue()) {
                String accKey = groupKey + "|" + acc;
                AccountSum sum = accMap.getOrDefault(accKey, new AccountSum());

                result.add(createAccountRow(base, acc, sum));
            }
        }

        return result;
    }*/

    private InventoryByAccountResponse createAccountRow(InventoryByAccountResponse source, String account, AccountSum sum) {
        InventoryByAccountResponse clone = new InventoryByAccountResponse();
        // Copy tất cả trừ các trường sẽ tính tổng
        BeanUtils.copyProperties(source, clone, "ghiNo", "ghiCo", "quantity", "unitCost", "thanhTien", "accountName");
        clone.setQuantity(source.getQuantity());
        clone.setUnitCost(source.getUnitCost());
        clone.setAmount(source.getAmount());
        clone.setDebitAmount(sum.debitAmount.abs());
        clone.setCreditAmount(sum.creditAmount.abs());

        // Lấy tên tài khoản
        AccountDTO accDto = accountMap.get(account);
        if (accDto != null) {
            clone.setAccountName(accDto.getCode() + " " + accDto.getName());
        } else {
            clone.setAccountName(account); // fallback
        }
        return clone;
    }

    // =====================================================
    // GROUP BY THEO 11 CỘT (giống SQL)
    // =====================================================
    private Map<GroupKey, InventoryByAccountResponse> groupByDisplayColumns(List<InventoryByAccountResponse> rows) {
        Map<GroupKey, InventoryByAccountResponse> grouped = new LinkedHashMap<>();
        for (InventoryByAccountResponse row : rows) {
            GroupKey key = new GroupKey(row);
            grouped.compute(key, (k, existing) -> {
                if (existing == null) {
                    InventoryByAccountResponse newRow = new InventoryByAccountResponse();
                    BeanUtils.copyProperties(row, newRow);
                    return newRow;
                } else {
                    existing.setQuantity(existing.getQuantity().add(row.getQuantity()));
                    existing.setUnitCost(existing.getUnitCost().add(row.getUnitCost()));
                    existing.setAmount(existing.getAmount().add(row.getAmount()));
                    existing.setDebitAmount(existing.getDebitAmount().add(row.getDebitAmount()));
                    existing.setCreditAmount(existing.getCreditAmount().add(row.getCreditAmount()).abs());
                    return existing;
                }
            });
        }
        return grouped;
    }

    private String buildGroupKey(InventoryByAccountResponse r) {
        return safeKey(r.getItemCode())
                + "|" + safeKey(r.getTransactionCode())
                + "|" + safeKey(r.getLotCode());
    }

    private String safeKey(Object val) {
        return val == null ? "NULL" : val.toString();
    }

    private BigDecimal safe(BigDecimal val) {
        return val == null ? BigDecimal.ZERO : val;
    }

    // =====================================================
    // KEY CHO GROUP BY
    // =====================================================
    static class GroupKey {
        private final String accountName;
        private final String lotCode;
        private final String maGd;
        private final String soCt;
        private final LocalDateTime transDate;
        private final String loaiGd;
        private final String itemCode;
        private final String itemName;
        private final String siteName;
        private final String warehouseName;
        private final String unitName;

        GroupKey(InventoryByAccountResponse r) {
            this.accountName = r.getAccountName();
            this.lotCode = r.getLotCode();
            this.maGd = r.getTransactionCode();
            this.soCt = r.getDocumentNumber();
            this.transDate = r.getTransDate();
            this.loaiGd = r.getTransactionType();
            this.itemCode = r.getItemCode();
            this.itemName = r.getItemName();
            this.siteName = r.getSiteName();
            this.warehouseName = r.getWarehouseName();
            this.unitName = r.getUnitName();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            GroupKey groupKey = (GroupKey) o;
            return Objects.equals(accountName, groupKey.accountName)
                    && Objects.equals(lotCode, groupKey.lotCode)
                    && Objects.equals(maGd, groupKey.maGd)
                    && Objects.equals(soCt, groupKey.soCt)
                    && Objects.equals(transDate, groupKey.transDate)
                    && Objects.equals(loaiGd, groupKey.loaiGd)
                    && Objects.equals(itemCode, groupKey.itemCode)
                    && Objects.equals(itemName, groupKey.itemName)
                    && Objects.equals(siteName, groupKey.siteName)
                    && Objects.equals(warehouseName, groupKey.warehouseName)
                    && Objects.equals(unitName, groupKey.unitName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(accountName, lotCode, maGd, soCt, transDate, loaiGd,
                    itemCode, itemName, siteName, warehouseName, unitName);
        }
    }

    // =====================================================
    // SORT (giống SQL)
    // =====================================================
    private List<InventoryByAccountResponse> sort(List<InventoryByAccountResponse> list) {
        return list.stream()
                .sorted(Comparator
                        .comparing(InventoryByAccountResponse::getWarehouseName, Comparator.nullsLast(String::compareTo))
                        .thenComparing(InventoryByAccountResponse::getItemCode, Comparator.nullsLast(String::compareTo))
                        .thenComparing(InventoryByAccountResponse::getSiteName, Comparator.nullsLast(String::compareTo))
                        .thenComparing(InventoryByAccountResponse::getTransDate, Comparator.nullsLast(LocalDateTime::compareTo)))
                .toList();
    }

    // =====================================================
    // LỚP ACCOUNT SUM
    // =====================================================
    static class AccountSum {
        BigDecimal debitAmount = BigDecimal.ZERO;
        BigDecimal creditAmount = BigDecimal.ZERO;

        void addDebitAmount(BigDecimal v) {
            if (v != null) debitAmount = debitAmount.add(v);
        }

        void addCreditAmount(BigDecimal v) {
            if (v != null) creditAmount = creditAmount.add(v);
        }
    }

    // =====================================================
    // TYPE CONVERTERS
    // =====================================================
    private Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Long) return (Long) o;
        if (o instanceof Integer) return ((Integer) o).longValue();
        if (o instanceof BigInteger) return ((BigInteger) o).longValue();
        return Long.valueOf(o.toString());
    }

    private String toStr(Object o) {
        return o == null ? null : o.toString();
    }

    private BigDecimal toBig(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal) return (BigDecimal) o;
        if (o instanceof Number) return BigDecimal.valueOf(((Number) o).doubleValue());
        return new BigDecimal(o.toString());
    }

    private LocalDateTime toDateTime(Object value) {

        if (value == null) {
            return null;
        }

        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }

        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime;
        }

        if (value instanceof Instant instant) {
            return instant
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime();
        }

        if (value instanceof java.util.Date date) {
            return date.toInstant()
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime();
        }

        if (value instanceof LocalDate localDate) {
            return localDate.atStartOfDay();
        }

        throw new IllegalArgumentException(
                "Unknown date type: " + value.getClass().getName()
        );
    }

}
