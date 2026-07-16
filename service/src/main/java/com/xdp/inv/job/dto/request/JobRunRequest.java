package com.xdp.inv.job.dto.request;

import lombok.Data;

import java.util.HashMap;
import java.util.Map;

@Data
public class JobRunRequest {

    private Map<String, Object> params = new HashMap<>();

}