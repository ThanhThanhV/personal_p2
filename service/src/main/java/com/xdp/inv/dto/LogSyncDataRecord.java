package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.LogSyncData;

public record LogSyncDataRecord<H>(H result, LogSyncData log) {

}
