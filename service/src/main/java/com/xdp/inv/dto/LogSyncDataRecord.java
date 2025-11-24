package com.xdp.inv.dto;

import com.xdp.inv.model.LogSyncData;

public record LogSyncDataRecord<H>(H result, LogSyncData log) {

}
