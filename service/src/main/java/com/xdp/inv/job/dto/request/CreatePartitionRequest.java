package com.xdp.inv.job.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDate;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CreatePartitionRequest {

    @NotNull(message = "fromDate is required")
    LocalDate fromDate;

    @NotNull(message = "toDate is required")
    LocalDate toDate;

}
