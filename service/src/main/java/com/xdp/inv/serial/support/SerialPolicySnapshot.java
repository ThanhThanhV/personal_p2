package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Anh chup cau hinh serial cua Item tai tung dong inv_transaction.
 *
 * <p>CREATE/UPDATE luu frozen=false de phieu nhap tiep tuc bam cau hinh Item.
 * START-REQUEST cap nhat lan cuoi va luu frozen=true. APPROVE chi doc snapshot
 * nay, vi vay thay doi Item sau khi gui duyet khong lam lech reservation.</p>
 */
public record SerialPolicySnapshot(
        int version,
        boolean required,
        String sourceType,
        boolean frozen
) {

    public static final String DATA_KEY = "serialPolicy";
    public static final int CURRENT_VERSION = 1;

    public static SerialPolicySnapshot fromItem(ItemDTO item, boolean frozen) {
        boolean required = SerialItemPolicy.requiresSerial(item);
        String sourceType = required && SerialItemPolicy.usesSupplierSerial(item)
                ? SerialSourceType.SUPPLIER.getValue()
                : SerialSourceType.SYSTEM.getValue();
        return new SerialPolicySnapshot(CURRENT_VERSION, required, sourceType, frozen);
    }

    public static Optional<SerialPolicySnapshot> fromTransaction(InvTransaction transaction) {
        if (transaction == null || transaction.getData() == null) {
            return Optional.empty();
        }
        Object raw = transaction.getData().get(DATA_KEY);
        if (!(raw instanceof Map<?, ?> values)) {
            return Optional.empty();
        }
        Object required = values.get("required");
        Object sourceType = values.get("sourceType");
        if (!(required instanceof Boolean) || !(sourceType instanceof String source)) {
            return Optional.empty();
        }
        int version = values.get("version") instanceof Number number
                ? number.intValue() : CURRENT_VERSION;
        boolean frozen = values.get("frozen") instanceof Boolean value && value;
        return Optional.of(new SerialPolicySnapshot(version, (Boolean) required, source, frozen));
    }

    public boolean sameConfiguration(SerialPolicySnapshot other) {
        return other != null
                && required == other.required
                && (!required || Objects.equals(sourceType, other.sourceType));
    }

    /** Ghi de rieng serialPolicy va giu nguyen cac du lieu khac cua transaction. */
    public void writeTo(InvTransaction transaction) {
        Map<String, Object> data = transaction.getData() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(transaction.getData());
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("version", version);
        values.put("required", required);
        values.put("sourceType", sourceType);
        values.put("frozen", frozen);
        data.put(DATA_KEY, values);
        transaction.setData(data);
    }
}
