package com.xdp.inv.mobile.dto.response;

import lombok.*;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SiteMobileResponse {

    private Long id;

    private String code;

    private String name;

    private String address;
}
