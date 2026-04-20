package com.peerpick.entity;

public enum VoucherOrderStatus {

    UNPAID(1, false),
    PAID(2, false),
    USED(3, true),
    CANCELED(4, true),
    REFUNDING(5, false),
    REFUNDED(6, true);

    private final int code;
    private final boolean terminal;

    VoucherOrderStatus(int code, boolean terminal) {
        this.code = code;
        this.terminal = terminal;
    }

    public int getCode() {
        return code;
    }

    public boolean isTerminal() {
        return terminal;
    }

    public static VoucherOrderStatus fromCode(Integer code) {
        if (code == null) {
            return null;
        }
        for (VoucherOrderStatus status : values()) {
            if (status.code == code) {
                return status;
            }
        }
        return null;
    }
}
