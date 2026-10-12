package com.xdp.inv.service.support;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;

/** Do thi theo tung request; ty le nghich dao giu chinh xac den phep tinh cuoi. */
public final class ItemExchangeBidirectionalGraph {
    private final Map<String, List<Edge>> edges = new TreeMap<>();
    private final Map<String, Boolean> wholeQuantityPolicies = new HashMap<>();
    private final Map<String, Fraction> factors = new HashMap<>();
    private final Map<String, String> components = new HashMap<>();
    private final boolean serial;
    private final Object itemReference;

    private ItemExchangeBidirectionalGraph(ItemDTO item) {
        serial = Boolean.TRUE.equals(item.getSerialRequired());
        itemReference = item.getCode() != null && !item.getCode().isBlank() ? item.getCode()
                : Objects.toString(item.getId(), null);
        Set<List<String>> configured = new HashSet<>();
        for (ItemExchangeDTO rule : item.getExchanges()) {
            if (rule == null || !Objects.equals(rule.getStatus(), ApplicationConstants.ENTITY_ACTIVE)) continue;
            String from = CodeValidator.validateAndNormalizeUnit(rule.getFromUnit());
            String to = CodeValidator.validateAndNormalizeUnit(rule.getToUnit());
            if (!configured.add(List.of(from, to))) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_persisted_duplicate, from + "->" + to);
            }
            if (rule.getRate() == null || rule.getRate().signum() <= 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_rate_positive);
            }
            validatePrecision(rule.getRate());
            boolean wholeQuantityOnly = Boolean.TRUE.equals(rule.getWholeQuantityOnly());
            if (serial && !wholeQuantityOnly) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_exchange_serial_decimal_invalid);
            }
            // Chi suy ra canh nguoc trong bo nho, khong sinh them row DB/history.
            // Giu phan so chinh xac: rate=3 thi nghich dao la 1/3, khong lam tron som.
            Fraction rate = Fraction.of(rule.getRate());
            edges.computeIfAbsent(from, ignored -> new ArrayList<>()).add(new Edge(to, rate));
            edges.computeIfAbsent(to, ignored -> new ArrayList<>()).add(new Edge(from, rate.inverse()));
            // Chinh sach thuoc don vi nhap; khong sao chep sang canh nguoc tu suy ra.
            Boolean previousPolicy = wholeQuantityPolicies.putIfAbsent(from, wholeQuantityOnly);
            if (previousPolicy != null && previousPolicy != wholeQuantityOnly) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_exchange_whole_quantity_conflict,
                        itemReference, from);
            }
        }
        validateConsistency();
    }

    public static ItemExchangeBidirectionalGraph compile(ItemDTO item) {
        if (item == null || item.getExchanges() == null) throw missing();
        return new ItemExchangeBidirectionalGraph(item);
    }

    private void validateConsistency() {
        // Kiem tra tat ca thanh phan lien thong, ke ca thanh phan khong duoc yeu cau quy doi.
        // Moi don vi co mot factor so voi root; gap lai don vi phai cho cung factor.
        for (String root : edges.keySet()) {
            if (factors.containsKey(root)) continue;
            factors.put(root, Fraction.ONE);
            components.put(root, root);
            Deque<String> pending = new ArrayDeque<>();
            pending.add(root);
            while (!pending.isEmpty()) {
                String from = pending.removeFirst();
                for (Edge edge : edges.get(from)) {
                    Fraction expected = factors.get(from).multiply(edge.rate());
                    Fraction previous = factors.putIfAbsent(edge.to(), expected);
                    if (previous == null) {
                        components.put(edge.to(), root);
                        pending.addLast(edge.to());
                    } else if (!previous.equals(expected)) {
                        // Bat ca canh nghich khai bao sai va chu trinh/duong dai co ty le khac.
                        // Khong chon duong ngan de bo qua mot cau hinh dang mau thuan.
                        throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_path_ambiguous,
                                itemReference, from, edge.to());
                    }
                }
            }
        }
    }

    /** Tim duong it canh nhat de giai thich quy doi, khong duyet lai khi tinh ty le. */
    public List<String> shortestPath(String fromUnit, String toUnit) {
        String source = CodeValidator.validateAndNormalizeUnit(fromUnit);
        String target = CodeValidator.validateAndNormalizeUnit(toUnit);
        if (!components.containsKey(source) || !components.containsKey(target)
                || !components.get(source).equals(components.get(target))) {
            throw missing();
        }
        Deque<String> pending = new ArrayDeque<>();
        // BFS danh dau ngay khi enqueue: moi dinh duyet mot lan, khong liet ke moi duong.
        Map<String, String> predecessor = new HashMap<>();
        pending.add(source);
        predecessor.put(source, source);
        while (!pending.isEmpty()) {
            String current = pending.removeFirst();
            if (current.equals(target)) {
                List<String> path = new ArrayList<>();
                for (String unit = target; !unit.equals(source); unit = predecessor.get(unit)) {
                    path.add(unit);
                }
                path.add(source);
                Collections.reverse(path);
                return List.copyOf(path);
            }
            for (Edge edge : edges.get(current)) {
                if (!predecessor.containsKey(edge.to())) {
                    predecessor.put(edge.to(), current);
                    pending.addLast(edge.to());
                }
            }
        }
        throw missing();
    }
    public BigDecimal convert(String fromUnit, String toUnit, BigDecimal quantity) {
        String source = CodeValidator.validateAndNormalizeUnit(fromUnit);
        String target = CodeValidator.validateAndNormalizeUnit(toUnit);
        validateSource(source, quantity);
        if (!components.containsKey(target) || !components.get(source).equals(components.get(target))) throw missing();
        return quantity(source, target, quantity);
    }

    public Map<String, BigDecimal> convertToAll(String fromUnit, BigDecimal quantity) {
        String source = CodeValidator.validateAndNormalizeUnit(fromUnit);
        validateSource(source, quantity);
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        for (String target : edges.keySet()) {
            if (components.get(source).equals(components.get(target))) result.put(target, quantity(source, target, quantity));
        }
        return result;
    }

    private void validateSource(String source, BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_quantity_not_positive);
        }
        if (!components.containsKey(source)) throw missing();
        if (serial && quantity.stripTrailingZeros().scale() > 0) throw serialError();
        if (Boolean.TRUE.equals(wholeQuantityPolicies.get(source))
                && quantity.stripTrailingZeros().scale() > 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_exchange_whole_quantity_required,
                    quantity.toPlainString());
        }
    }

    private BigDecimal quantity(String source, String target, BigDecimal quantity) {
        // Graph da nhat quan nen moi duong deu cung ty le. Lay factor dich/nguon
        // thay vi BFS lai tren tung dong import/sync; shortestPath chi dung de giai thich.
        Fraction factor = factors.get(target).multiply(factors.get(source).inverse());
        BigDecimal result;
        try {
            result = quantity.multiply(new BigDecimal(factor.numerator())).divide(new BigDecimal(factor.denominator()));
        } catch (ArithmeticException exception) {
            // Khong lam tron so vo han tuan hoan khi tao snapshot ton kho lich su.
            throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_result_non_terminating, quantity.toPlainString(), source, target);
        }
        if (serial && result.stripTrailingZeros().scale() > 0) throw serialError();
        validatePrecision(result);
        return result;
    }

    private static void validatePrecision(BigDecimal value) {
        BigDecimal normalized = value.stripTrailingZeros();
        if (normalized.scale() > 12 || normalized.precision() - normalized.scale() > 26) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_exchange_precision_exceeded, value.toPlainString());
        }
    }

    private static BusinessException missing() {
        return new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_found_quantity_exchange);
    }
    private static BusinessException serialError() {
        return new BusinessException(ApplicationConstants.ValidationCode.serial_validate_invalid_quantity_integer);
    }
    private record Edge(String to, Fraction rate) { }
    private record Fraction(BigInteger numerator, BigInteger denominator) {
        private static final Fraction ONE = new Fraction(BigInteger.ONE, BigInteger.ONE);
        private Fraction {
            // Rut gon de so sanh ty le bang equals ma khong dung tolerance/sai so float.
            BigInteger divisor = numerator.gcd(denominator);
            numerator = numerator.divide(divisor);
            denominator = denominator.divide(divisor);
        }
        private static Fraction of(BigDecimal value) {
            int scale = value.scale();
            return scale >= 0 ? new Fraction(value.unscaledValue(), BigInteger.TEN.pow(scale))
                    : new Fraction(value.unscaledValue().multiply(BigInteger.TEN.pow(-scale)), BigInteger.ONE);
        }
        private Fraction multiply(Fraction other) {
            return new Fraction(numerator.multiply(other.numerator), denominator.multiply(other.denominator));
        }
        private Fraction inverse() { return new Fraction(denominator, numerator); }
    }
}
