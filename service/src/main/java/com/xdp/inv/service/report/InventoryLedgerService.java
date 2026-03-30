package com.xdp.inv.service.report;

import com.xdp.inv.dto.md.AccountDto;
import com.xdp.inv.dto.response.InventoryByAccountResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.utils.RowMapperUtils;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryLedgerService {

    final InvHeaderRepo invHeaderRepo;
    final ItemRepo itemRepo;
    final WarehouseRepo warehouseRepo;
    final SiteRepo siteRepo;
    final LotMasterRepo lotMasterRepo;
    final ExecuteErpMdService executeErpMdService;
    final UnitSharedService unitSharedService;

    Map<String, AccountDto> accountMap; // lưu để lấy tên tài khoản

    // =====================================================
    // ENTRY POINT
    // =====================================================
    public List<InventoryByAccountResponse> getReport(Long companyId, String uid) {
        // Load du lieu goc (Giong CTE giao_dich)
        List<InventoryByAccountResponse> rawList = loadAll(companyId);
        if (rawList.isEmpty())
            return List.of();

        // Gan thong tin master (item, lot, site, warehouse, unit)
        enrichMaster(companyId, rawList, uid);

        // Build map Tai khoan theo nhom (item_id, ma_gd, lot_id)
        Map<String, AccountSum> accMap = buildAccountMapByGroup(rawList);

        // Tao cac dong mo rong (Moi dong raw ghep voi moi tai khoan trong nhom)
        List<InventoryByAccountResponse> expandedRows = expandRows(rawList, accMap);

        // Gom nhom theo cot (giong GROUP BY cuoi cung)
        Map<GroupKey, InventoryByAccountResponse> grouped = groupByDisplayColumns(expandedRows);

        // Sap xep va tra ve du lieu
        List<InventoryByAccountResponse> result = new ArrayList<>(grouped.values());
        return sort(result);
    }

    // =====================================================
    // LOAD UNION ALL (đã sửa transfer và adjustment)
    // =====================================================
    private List<InventoryByAccountResponse> loadAll(Long cid) {
        List<InventoryByAccountResponse> list = new ArrayList<>();
        list.addAll(map(invHeaderRepo.inbound(cid)));
        list.addAll(map(invHeaderRepo.outboundAvg(cid)));
        list.addAll(map(invHeaderRepo.outboundOther(cid)));
        list.addAll(map(invHeaderRepo.adjustment(cid)));      // đã bỏ NOT EXISTS
        list.addAll(map(invHeaderRepo.transfer(cid)));        // đã LEFT JOIN
        list.addAll(map(invHeaderRepo.splitLot(cid)));
        list.addAll(map(invHeaderRepo.stockTakeAdjust(cid)));
        list.addAll(map(invHeaderRepo.mergeLot(cid)));
        return list;
    }

    private List<InventoryByAccountResponse> map(List<Object[]> rows) {
        return rows.stream().map(this::mapRow).toList();
    }

    private InventoryByAccountResponse mapRow(Object[] r) {
        InventoryByAccountResponse d = new InventoryByAccountResponse();

        d.setItemId(RowMapperUtils.getLong(r, 0));
        d.setTransactionCode(RowMapperUtils.getString(r, 1));
        d.setDocumentNumber(RowMapperUtils.getString(r, 2));
        d.setTransDate(RowMapperUtils.getDateTime(r, 3));
        d.setLotId(RowMapperUtils.getLong(r, 4));
        d.setSiteId(RowMapperUtils.getLong(r, 5));
        d.setWarehouseId(RowMapperUtils.getLong(r, 6));
        d.setQuantity(RowMapperUtils.getBigDecimal(r, 7));
        d.setUnitCost(RowMapperUtils.getBigDecimal(r, 8));
        d.setThanhTien(RowMapperUtils.getBigDecimal(r, 9));
        d.setTransactionType(RowMapperUtils.getString(r, 10));
        d.setCredit(RowMapperUtils.getString(r, 11));
        d.setDebit(RowMapperUtils.getString(r, 12));
        d.setCanceled(RowMapperUtils.getBoolean(r, 13));
        d.setRefCode(RowMapperUtils.getString(r, 14));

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
    private void enrichMaster(Long cid, List<InventoryByAccountResponse> list, String uid) {
        Set<Long> itemIds = list.stream().map(InventoryByAccountResponse::getItemId).collect(Collectors.toSet());
        Set<Long> lotIds = list.stream().map(InventoryByAccountResponse::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = list.stream().map(InventoryByAccountResponse::getSiteId).collect(Collectors.toSet());
        Set<Long> whIds = list.stream().map(InventoryByAccountResponse::getWarehouseId).collect(Collectors.toSet());

        Map<Long, Item> itemMap = itemRepo.findAllByCompanyIdAndIdIn(cid, itemIds)
                .stream().collect(Collectors.toMap(Item::getId, x -> x));
        Map<Long, LotMaster> lotMap = lotMasterRepo.findAllByCompanyIdAndIdIn(cid, lotIds)
                .stream().collect(Collectors.toMap(LotMaster::getId, x -> x));
        Map<Long, Site> siteMap = siteRepo.findAllByCompanyIdAndIdIn(cid, siteIds)
                .stream().collect(Collectors.toMap(Site::getId, x -> x));
        Map<Long, Warehouse> whMap = warehouseRepo.findAllByCompanyIdAndIdIn(cid, whIds)
                .stream().collect(Collectors.toMap(Warehouse::getId, x -> x));

        // Lưu accountMap để dùng sau
        accountMap = executeErpMdService.getAllErpAccountByCompany(cid, uid)
                .stream()
                .collect(Collectors.toMap(AccountDto::getCode, x -> x, (a, b) -> a));

        Map<String, UnitInfo> unitMap = unitSharedService
                .getAllUnitInfoByCompany(cid, "all", 1)
                .stream()
                .collect(Collectors.toMap(
                        UnitInfo::getCode,
                        Function.identity(),
                        (existing, replacement) -> existing
                ));

        for (InventoryByAccountResponse r : list) {
            Item item = itemMap.get(r.getItemId());
            if (item != null) {
                r.setItemCode(item.getCode());
                r.setItemName(item.getName());
                UnitInfo u = unitMap.get(item.getUnit());
                if (u != null) r.setUnitName(u.getName());
            }
            LotMaster lot = lotMap.get(r.getLotId());
            if (lot != null) r.setLotCode(lot.getCode());
            Site s = siteMap.get(r.getSiteId());
            if (s != null) r.setSiteName(s.getName());
            Warehouse w = whMap.get(r.getWarehouseId());
            if (w != null) r.setWarehouseName(w.getName());
        }
    }

    // =====================================================
    // XÂY DỰNG MAP TÀI KHOẢN THEO NHÓM (item_id, ma_gd, lot_id)
    // =====================================================
    private Map<String, AccountSum> buildAccountMapByGroup(List<InventoryByAccountResponse> list) {
        Map<String, AccountSum> map = new HashMap<>();

        for (InventoryByAccountResponse r : list) {
            String key = buildGroupKey(r);

            AccountSum sum = map.computeIfAbsent(key, k -> new AccountSum());
            if (r.getCredit() != null) {
                sum.addCreditAmount(r.getThanhTien());
            }
            if (r.getDebit() != null) {
                sum.addDebitAmount(r.getThanhTien());
            }
        }

        return map;
    }

    // =====================================================
    // XÂY DỰNG DANH SÁCH CÁC TÀI KHOẢN TRONG MỖI NHÓM
    // =====================================================
    private Map<String, Set<String>> buildGroupAccounts(List<InventoryByAccountResponse> list) {
        Map<String, Set<String>> groupAccounts = new HashMap<>();
        for (InventoryByAccountResponse r : list) {
            String groupKey = r.getItemId() + "|" + r.getTransactionCode() + "|" + r.getLotId();
            Set<String> accounts = groupAccounts.computeIfAbsent(groupKey, k -> new HashSet<>());
            if (r.getCredit() != null) accounts.add(r.getCredit());
            if (r.getDebit() != null) accounts.add(r.getDebit());
        }
        return groupAccounts;
    }

    // =====================================================
    // MỞ RỘNG DÒNG: mỗi dòng raw ghép với mọi tài khoản trong nhóm
    // =====================================================
    private List<InventoryByAccountResponse> expandRows(
            List<InventoryByAccountResponse> rawList,
            Map<String, AccountSum> accMap
    ) {
        Map<String, InventoryByAccountResponse> groupMap = new LinkedHashMap<>();

        for (InventoryByAccountResponse r : rawList) {
            groupMap.putIfAbsent(buildGroupKey(r), r);
        }

        List<InventoryByAccountResponse> result = new ArrayList<>();

        for (Map.Entry<String, InventoryByAccountResponse> entry : groupMap.entrySet()) {
            String groupKey = entry.getKey();
            InventoryByAccountResponse r = entry.getValue();

            boolean hasAccount = false;

            // Debit
            if (ObjectUtils.isNotEmpty(r.getDebit())) {
                result.add(buildAccountRow(r, groupKey, r.getDebit(), accMap, true));
                hasAccount = true;
            }

            // Credit
            if (ObjectUtils.isNotEmpty(r.getCredit())) {
                result.add(buildAccountRow(r, groupKey, r.getCredit(), accMap, false));
                hasAccount = true;
            }

            // Không có account
            if (!hasAccount) {
                result.add(buildNoAccountRow(r));
            }
        }

        return result;
    }

    private InventoryByAccountResponse buildAccountRow(
            InventoryByAccountResponse source,
            String groupKey,
            String account,
            Map<String, AccountSum> accMap,
            boolean isDebit
    ) {
        InventoryByAccountResponse clone = new InventoryByAccountResponse();

        BeanUtils.copyProperties(source, clone, "accountName", "debitAmount", "creditAmount");

        // Lấy sum đúng account
        String accKey = groupKey + "|" + account;
        AccountSum sum = accMap.get(accKey);

        BigDecimal debit = BigDecimal.ZERO;
        BigDecimal credit = BigDecimal.ZERO;

        if (sum != null) {
            if (isDebit) {
                debit = safe(sum.debitAmount);
            } else {
                credit = safe(sum.creditAmount);
            }
        }

        clone.setDebitAmount(debit);
        clone.setCreditAmount(credit);

        // Set account name
        AccountDto accDto = accountMap.get(account);
        clone.setAccountName(accDto != null
                ? accDto.getCode() + " " + accDto.getName()
                : account);

        return clone;
    }

    private InventoryByAccountResponse buildNoAccountRow(InventoryByAccountResponse source) {
        InventoryByAccountResponse clone = new InventoryByAccountResponse();

        BeanUtils.copyProperties(source, clone, "accountName", "debitAmount", "creditAmount");

        clone.setDebitAmount(BigDecimal.ZERO);
        clone.setCreditAmount(BigDecimal.ZERO);
        clone.setAccountName(null);

        return clone;
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.abs();
    }

    /*private InventoryByAccountResponse createAccountRow(InventoryByAccountResponse source,
                                                        String account,
                                                        AccountSum sum,
                                                        boolean isDebit
    ) {
        InventoryByAccountResponse clone = new InventoryByAccountResponse();
        // Copy tất cả trừ các trường sẽ tính tổng
        BeanUtils.copyProperties(source, clone, "ghiNo", "ghiCo", "quantity", "unitCost", "thanhTien", "accountName");
        clone.setQuantity(source.getQuantity());
        clone.setUnitCost(source.getUnitCost());
        clone.setThanhTien(source.getThanhTien());

        if (isDebit) {
            clone.setDebitAmount(sum.debitAmount.abs());
            clone.setCreditAmount(BigDecimal.ZERO);
        } else {
            clone.setCreditAmount(sum.creditAmount.abs());
            clone.setDebitAmount(BigDecimal.ZERO);
        }

        // Lấy tên tài khoản
        AccountDto accDto = accountMap.get(account);
        if (accDto != null) {
            clone.setAccountName(accDto.getCode() + " " + accDto.getName());
        } else {
            clone.setAccountName(account);
        }

        return clone;
    }*/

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
                    existing.setThanhTien(existing.getThanhTien().add(row.getThanhTien()));
                    existing.setDebitAmount(existing.getDebitAmount().add(row.getDebitAmount()));
                    existing.setCreditAmount(existing.getCreditAmount().add(row.getCreditAmount()).abs());
                    return existing;
                }
            });
        }
        return grouped;
    }

    private String buildGroupKey(InventoryByAccountResponse r) {
        return r.getItemId() + "|" + r.getTransactionCode();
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

    private LocalDateTime toDateTime(Object o) {
        if (o == null) return null;
        if (o instanceof Timestamp) return ((Timestamp) o).toLocalDateTime();
        if (o instanceof LocalDateTime) return (LocalDateTime) o;
        if (o instanceof Date) {
            return ((Date) o).toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
        }
        throw new RuntimeException("Unknown date type: " + o.getClass());
    }
}