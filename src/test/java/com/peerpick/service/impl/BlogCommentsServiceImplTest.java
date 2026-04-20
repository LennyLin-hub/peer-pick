package com.peerpick.service.impl;

import com.peerpick.dto.Result;
import com.peerpick.dto.UserDTO;
import com.peerpick.entity.Blog;
import com.peerpick.entity.BlogComments;
import com.peerpick.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlogCommentsServiceImplTest {

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void saveCommentSetsDefaultsAndIncrementsBlogCount() {
        TestBlogCommentsServiceImpl service = new TestBlogCommentsServiceImpl();
        service.blog = new Blog().setId(10L);
        service.saveResult = true;
        service.incrementResult = true;
        UserDTO user = new UserDTO();
        user.setId(5L);
        UserHolder.saveUser(user);
        BlogComments comment = new BlogComments();
        comment.setId(100L);
        comment.setBlogId(10L);
        comment.setContent("test");

        Result result = service.saveComment(comment);

        assertTrue(result.getSuccess());
        assertEquals(100L, result.getData());
        assertEquals(5L, service.savedComment.getUserId());
        assertEquals(0L, service.savedComment.getParentId());
        assertEquals(0L, service.savedComment.getAnswerId());
        assertEquals(0, service.savedComment.getLiked());
        assertEquals(Boolean.FALSE, service.savedComment.getStatus());
        assertEquals(10L, service.incrementedBlogId);
    }

    @Test
    void saveCommentRejectsBlankContent() {
        TestBlogCommentsServiceImpl service = new TestBlogCommentsServiceImpl();
        UserDTO user = new UserDTO();
        user.setId(5L);
        UserHolder.saveUser(user);
        BlogComments comment = new BlogComments();
        comment.setBlogId(10L);
        comment.setContent(" ");

        Result result = service.saveComment(comment);

        assertFalse(result.getSuccess());
        assertEquals("评论内容不能为空", result.getErrorMsg());
    }

    @Test
    void queryBlogCommentsNormalizesArguments() {
        TestBlogCommentsServiceImpl service = new TestBlogCommentsServiceImpl();
        service.comments = Arrays.asList(new BlogComments(), new BlogComments());

        Result result = service.queryBlogComments(9L, 0, null);

        assertTrue(result.getSuccess());
        assertEquals(service.comments, result.getData());
        assertEquals(9L, service.loadedBlogId);
        assertEquals(0L, service.loadedParentId);
        assertEquals(1, service.loadedCurrent);
    }

    @Test
    void queryBlogCommentsRejectsMissingBlogId() {
        TestBlogCommentsServiceImpl service = new TestBlogCommentsServiceImpl();

        Result result = service.queryBlogComments(null, 1, 0L);

        assertFalse(result.getSuccess());
        assertEquals("探店id不能为空", result.getErrorMsg());
    }

    private static class TestBlogCommentsServiceImpl extends BlogCommentsServiceImpl {
        private Blog blog;
        private boolean saveResult;
        private boolean incrementResult;
        private BlogComments savedComment;
        private Long incrementedBlogId;
        private List<BlogComments> comments = Collections.emptyList();
        private Long loadedBlogId;
        private Long loadedParentId;
        private Integer loadedCurrent;

        @Override
        protected Blog getBlogById(Long blogId) {
            return blog;
        }

        @Override
        protected boolean saveCommentRecord(BlogComments blogComments) {
            this.savedComment = blogComments;
            return saveResult;
        }

        @Override
        protected boolean incrementBlogCommentCount(Long blogId) {
            this.incrementedBlogId = blogId;
            return incrementResult;
        }

        @Override
        protected List<BlogComments> loadComments(Long blogId, Long parentId, Integer current) {
            this.loadedBlogId = blogId;
            this.loadedParentId = parentId;
            this.loadedCurrent = current;
            return comments;
        }
    }
}
