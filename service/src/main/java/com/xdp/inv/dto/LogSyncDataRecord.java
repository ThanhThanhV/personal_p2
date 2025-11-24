package com.xdp.inv.dto;

import com.xdp.inv.model.LogSyncData;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public record LogSyncDataRecord<H>(H result, LogSyncData log) {

}
