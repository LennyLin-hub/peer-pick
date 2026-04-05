package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.entity.Blog;
import com.hmdp.entity.BlogComments;
import com.hmdp.service.IBlogCommentsService;
import com.hmdp.service.IBlogService;
import com.hmdp.service.IVoucherOrderService;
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
