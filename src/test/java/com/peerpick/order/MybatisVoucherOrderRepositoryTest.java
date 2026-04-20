package com.peerpick.order;

import com.peerpick.entity.VoucherOrder;
import com.peerpick.mapper.VoucherOrderMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MybatisVoucherOrderRepositoryTest {

    @Test
    void countByUserIdAndVoucherIdBindsDynamicTableToUserShard() {
        VoucherOrderMapper mapper = mock(VoucherOrderMapper.class);
        VoucherOrderShardRouter router = userId -> new VoucherOrderShardRouter.VoucherOrderShard(
                2, 1, "tb_voucher_order_01", "tb_voucher_order_reconcile_01");
        MybatisVoucherOrderRepository repository = new MybatisVoucherOrderRepository(mapper, router);

        when(mapper.selectCount(any())).thenAnswer(invocation -> {
            assertEquals("tb_voucher_order_01",
                    VoucherOrderRoutingContext.resolveTableName(VoucherOrder.LOGICAL_TABLE_NAME));
            return 1L;
        });

        long count = repository.countByUserIdAndVoucherId(11L, 22L);

        assertEquals(1L, count);
        assertEquals(VoucherOrder.LOGICAL_TABLE_NAME,
                VoucherOrderRoutingContext.resolveTableName(VoucherOrder.LOGICAL_TABLE_NAME));
    }

    @Test
    void saveBindsInsertToResolvedUserShardAndClearsContextAfterward() {
        VoucherOrderMapper mapper = mock(VoucherOrderMapper.class);
        VoucherOrderShardRouter router = userId -> new VoucherOrderShardRouter.VoucherOrderShard(
                2, 0, "tb_voucher_order_00", "tb_voucher_order_reconcile_00");
        MybatisVoucherOrderRepository repository = new MybatisVoucherOrderRepository(mapper, router);

        doAnswer(invocation -> {
            assertEquals("tb_voucher_order_00",
                    VoucherOrderRoutingContext.resolveTableName(VoucherOrder.LOGICAL_TABLE_NAME));
            return 1;
        }).when(mapper).insert(any(VoucherOrder.class));

        VoucherOrder voucherOrder = new VoucherOrder();
        voucherOrder.setId(1L);
        voucherOrder.setUserId(10L);
        voucherOrder.setVoucherId(20L);

        repository.save(voucherOrder);

        assertEquals(VoucherOrder.LOGICAL_TABLE_NAME,
                VoucherOrderRoutingContext.resolveTableName(VoucherOrder.LOGICAL_TABLE_NAME));
    }
}
