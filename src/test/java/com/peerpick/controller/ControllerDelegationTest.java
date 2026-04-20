package com.peerpick.controller;

import com.peerpick.dto.Result;
import com.peerpick.entity.Blog;
import com.peerpick.entity.BlogComments;
import com.peerpick.service.IBlogCommentsService;
import com.peerpick.service.IBlogService;
import com.peerpick.service.IVoucherOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ControllerDelegationTest {

    @Test
    void voucherOrderControllerCallsSeckillServiceOnce() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.ok(1L);
        when(voucherOrderService.seckillVoucher(1L)).thenReturn(expected);

        Result actual = controller.seckillVoucher(1L);

        assertSame(expected, actual);
        verify(voucherOrderService).seckillVoucher(1L);
    }

    @Test
    void voucherOrderControllerDelegatesRetryLedgerQuery() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.ok("detail");
        when(voucherOrderService.queryRetryLedger(100L)).thenReturn(expected);

        Result actual = controller.queryRetryLedger(100L);

        assertSame(expected, actual);
        verify(voucherOrderService).queryRetryLedger(100L);
    }

    @Test
    void voucherOrderControllerDelegatesRetryLedgerSummary() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.ok("summary");
        when(voucherOrderService.queryRetryLedgerSummary()).thenReturn(expected);

        Result actual = controller.queryRetryLedgerSummary();

        assertSame(expected, actual);
        verify(voucherOrderService).queryRetryLedgerSummary();
    }

    @Test
    void voucherOrderControllerDelegatesMessageAuditTrailQuery() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.ok("audit");
        when(voucherOrderService.queryVoucherOrderMessageAuditTrail(104L)).thenReturn(expected);

        Result actual = controller.queryVoucherOrderMessageAuditTrail(104L);

        assertSame(expected, actual);
        verify(voucherOrderService).queryVoucherOrderMessageAuditTrail(104L);
    }

    @Test
    void voucherOrderControllerPreservesMessageAuditTrailOrderIdValidation() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.fail("订单id不能为空");
        when(voucherOrderService.queryVoucherOrderMessageAuditTrail(null)).thenReturn(expected);

        Result actual = controller.queryVoucherOrderMessageAuditTrail(null);

        assertSame(expected, actual);
        verify(voucherOrderService).queryVoucherOrderMessageAuditTrail(null);
    }

    @Test
    void voucherOrderControllerDelegatesRetryLedgerAdminSummary() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.ok("admin-summary");
        when(voucherOrderService.queryRetryLedgerSummary()).thenReturn(expected);

        Result actual = controller.queryRetryLedgerAdminSummary();

        assertSame(expected, actual);
        verify(voucherOrderService).queryRetryLedgerSummary();
    }

    @Test
    void voucherOrderControllerDelegatesRetryLedgerClear() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.ok();
        when(voucherOrderService.clearRetryLedgerEntry(101L)).thenReturn(expected);

        Result actual = controller.clearRetryLedgerEntry(101L);

        assertSame(expected, actual);
        verify(voucherOrderService).clearRetryLedgerEntry(101L);
    }

    @Test
    void voucherOrderControllerDelegatesRetryLedgerReplay() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.ok();
        when(voucherOrderService.replayRetryLedgerEntry(102L)).thenReturn(expected);

        Result actual = controller.replayRetryLedgerEntry(102L);

        assertSame(expected, actual);
        verify(voucherOrderService).replayRetryLedgerEntry(102L);
    }

    @Test
    void voucherOrderControllerDelegatesRetryLedgerDeadLetter() {
        IVoucherOrderService voucherOrderService = mock(IVoucherOrderService.class);
        VoucherOrderController controller = new VoucherOrderController();
        ReflectionTestUtils.setField(controller, "voucherOrderService", voucherOrderService);
        Result expected = Result.ok();
        when(voucherOrderService.markRetryLedgerDeadLetter(103L)).thenReturn(expected);

        Result actual = controller.markRetryLedgerDeadLetter(103L);

        assertSame(expected, actual);
        verify(voucherOrderService).markRetryLedgerDeadLetter(103L);
    }

    @Test
    void blogControllerSaveDelegatesToBlogService() {
        IBlogService blogService = mock(IBlogService.class);
        BlogController controller = new BlogController();
        ReflectionTestUtils.setField(controller, "blogService", blogService);
        Blog blog = new Blog();
        Result expected = Result.ok(2L);
        when(blogService.saveBlog(blog)).thenReturn(expected);

        Result actual = controller.saveBlog(blog);

        assertSame(expected, actual);
        verify(blogService).saveBlog(blog);
    }

    @Test
    void blogCommentsControllerDelegatesToCommentService() {
        IBlogCommentsService blogCommentsService = mock(IBlogCommentsService.class);
        BlogCommentsController controller = new BlogCommentsController();
        ReflectionTestUtils.setField(controller, "blogCommentsService", blogCommentsService);
        BlogComments blogComments = new BlogComments();
        Result saveResult = Result.ok(3L);
        Result queryResult = Result.ok(blogComments);
        when(blogCommentsService.saveComment(blogComments)).thenReturn(saveResult);
        when(blogCommentsService.queryBlogComments(8L, 2, 0L)).thenReturn(queryResult);

        Result actualSave = controller.saveComment(blogComments);
        Result actualQuery = controller.queryBlogComments(8L, 2, 0L);

        assertSame(saveResult, actualSave);
        assertSame(queryResult, actualQuery);
        verify(blogCommentsService).saveComment(blogComments);
        verify(blogCommentsService).queryBlogComments(8L, 2, 0L);
    }
}
