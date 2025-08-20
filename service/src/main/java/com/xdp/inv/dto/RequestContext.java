package com.xdp.inv.dto;

import io.vertx.core.json.JsonObject;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Date;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RequestContext implements Serializable {
    private Long companyId;
    private String application;
    private String requester;
    private Date requestTime;
    private String locale;

    public static RequestContext of(Long companyId, String requester, Map<String, Object> payload) {
        return of(companyId, requester, new JsonObject(payload));
    }

    public static RequestContext of(Long companyId, String requester, JsonObject payload) {
        return RequestContext.builder().companyId(companyId).requester(requester).application(payload.getString("application")).requestTime(new Date()).build();
    }

    public static RequestContext of(Long companyId, String requester) {
        return RequestContext.builder().companyId(companyId).requester(requester).requestTime(new Date()).build();
    }

    public static RequestContext of(Long companyId, String requester, String locale, Map<String, Object> payload) {
        return of(companyId, requester, locale, new JsonObject(payload));
    }

    public static RequestContext of(Long companyId, String requester, String locale, JsonObject payload) {
        return RequestContext.builder().companyId(companyId).requester(requester).application(payload.getString("application")).requestTime(new Date()).locale(locale).build();
    }

    public static RequestContext of(Long companyId, String requester, String locale) {
        return RequestContext.builder().companyId(companyId).requester(requester).requestTime(new Date()).locale(locale).build();
    }
}
