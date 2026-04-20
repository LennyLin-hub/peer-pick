package com.peerpick.order;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class VoucherOrderMessageAuditEntry {

    private Long orderId;
    private Long userId;
    private Long voucherId;
    private String eventType;
    private String stage;
    private String detail;
    private Long occurredAt;
}
