package com.xdp.inv.handler.import_data.dto;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.experimental.FieldDefaults;

@Getter
@Builder
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ImportResult {

    @Builder.Default
    boolean success = false;

    int successCount;

    ImportErrors errors;

    public static ImportResult success(int count) {
        return new ImportResult(true, count, null);
    }

    public static ImportResult partial(int count, ImportErrors errors) {
        return new ImportResult(false, count, errors);
    }

}
