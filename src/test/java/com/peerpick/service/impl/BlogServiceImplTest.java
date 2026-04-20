package com.peerpick.service.impl;

import com.peerpick.dto.Result;
import com.peerpick.dto.ScrollResult;
import com.peerpick.dto.UserDTO;
import com.peerpick.entity.Blog;
import com.peerpick.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.ZSetOperations;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlogServiceImplTest {

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void queryBlogOfFollowReturnsEmptyScrollResultWhenFeedIsEmpty() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();
        service.feedEntries = Collections.emptySet();
        UserHolder.saveUser(createUser(1L));

        Result result = service.queryBlogOfFollow(100L, 0);

        assertTrue(result.getSuccess());
        ScrollResult scrollResult = (ScrollResult) result.getData();
        assertTrue(scrollResult.getList().isEmpty());
        assertEquals(Long.valueOf(100L), scrollResult.getMinTime());
        assertEquals(Integer.valueOf(0), scrollResult.getOffset());
        assertEquals(Long.valueOf(1L), service.loadedUserId);
    }

    @Test
    void queryBlogOfFollowPreservesCursorWhenNoMoreItemsRemain() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();
        service.feedEntries = null;
        UserHolder.saveUser(createUser(2L));

        Result result = service.queryBlogOfFollow(88L, 3);

        assertTrue(result.getSuccess());
        ScrollResult scrollResult = (ScrollResult) result.getData();
        assertTrue(scrollResult.getList().isEmpty());
        assertEquals(Long.valueOf(88L), scrollResult.getMinTime());
        assertEquals(Integer.valueOf(3), scrollResult.getOffset());
        assertEquals(Long.valueOf(2L), service.loadedUserId);
    }

    @Test
    void queryBlogOfFollowCarriesForwardOffsetWhenPageEndsOnOlderTimestamp() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();
        service.feedEntries = orderedEntries(
                entry("11", 5D),
                entry("12", 4D)
        );
        service.blogs = Arrays.asList(new Blog().setId(11L), new Blog().setId(12L));
        UserHolder.saveUser(createUser(3L));

        Result result = service.queryBlogOfFollow(10L, 2);

        assertTrue(result.getSuccess());
        ScrollResult scrollResult = (ScrollResult) result.getData();
        assertSame(service.blogs, scrollResult.getList());
        assertEquals(Long.valueOf(4L), scrollResult.getMinTime());
        assertEquals(Integer.valueOf(3), scrollResult.getOffset());
        assertEquals(Arrays.asList(11L, 12L), service.loadedBlogIds);
        assertSame(service.blogs, service.enrichedBlogs);
    }

    @Test
    void queryBlogOfFollowKeepsDuplicateCountWhenPageEndsOnSameTimestamp() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();
        service.feedEntries = orderedEntries(
                entry("21", 4D),
                entry("22", 4D)
        );
        service.blogs = Arrays.asList(new Blog().setId(21L), new Blog().setId(22L));
        UserHolder.saveUser(createUser(4L));

        Result result = service.queryBlogOfFollow(4L, 2);

        assertTrue(result.getSuccess());
        ScrollResult scrollResult = (ScrollResult) result.getData();
        assertEquals(Long.valueOf(4L), scrollResult.getMinTime());
        assertEquals(Integer.valueOf(2), scrollResult.getOffset());
    }

    @Test
    void likeBlogRejectsWhenUserIsNotLoggedIn() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();

        Result result = service.likeBlog(1L);

        assertFalse(result.getSuccess());
        assertEquals("请先登录", result.getErrorMsg());
        assertNull(service.loadedBlogId);
        assertNull(service.scoreCheckedKey);
    }

    @Test
    void likeBlogRejectsMissingBlogId() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();
        UserHolder.saveUser(createUser(5L));

        Result result = service.likeBlog(null);

        assertFalse(result.getSuccess());
        assertEquals("笔记不存在！", result.getErrorMsg());
        assertNull(service.loadedBlogId);
        assertNull(service.scoreCheckedKey);
    }

    @Test
    void likeBlogRejectsNonexistentBlogWithoutTouchingLikeState() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();
        UserHolder.saveUser(createUser(6L));

        Result result = service.likeBlog(9L);

        assertFalse(result.getSuccess());
        assertEquals("笔记不存在！", result.getErrorMsg());
        assertEquals(Long.valueOf(9L), service.loadedBlogId);
        assertNull(service.scoreCheckedKey);
        assertNull(service.incrementedBlogId);
        assertNull(service.decrementedBlogId);
        assertNull(service.addedKey);
        assertNull(service.removedKey);
    }

    @Test
    void likeBlogAddsLikeForExistingBlog() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();
        service.blog = new Blog().setId(10L);
        service.incrementResult = true;
        UserHolder.saveUser(createUser(7L));

        Result result = service.likeBlog(10L);

        assertTrue(result.getSuccess());
        assertEquals(Long.valueOf(10L), service.loadedBlogId);
        assertEquals("blog:liked:10", service.scoreCheckedKey);
        assertEquals(Long.valueOf(7L), service.scoreCheckedUserId);
        assertEquals(Long.valueOf(10L), service.incrementedBlogId);
        assertNull(service.decrementedBlogId);
        assertEquals("blog:liked:10", service.addedKey);
        assertEquals(Long.valueOf(7L), service.addedUserId);
        assertNull(service.removedKey);
    }

    @Test
    void likeBlogRemovesLikeWhenAlreadyLiked() {
        TestBlogServiceImpl service = new TestBlogServiceImpl();
        service.blog = new Blog().setId(11L);
        service.likeScore = 1D;
        service.decrementResult = true;
        UserHolder.saveUser(createUser(8L));

        Result result = service.likeBlog(11L);

        assertTrue(result.getSuccess());
        assertEquals("blog:liked:11", service.scoreCheckedKey);
        assertEquals(Long.valueOf(8L), service.scoreCheckedUserId);
        assertNull(service.incrementedBlogId);
        assertEquals(Long.valueOf(11L), service.decrementedBlogId);
        assertNull(service.addedKey);
        assertEquals("blog:liked:11", service.removedKey);
        assertEquals(Long.valueOf(8L), service.removedUserId);
    }

    private UserDTO createUser(Long userId) {
        UserDTO user = new UserDTO();
        user.setId(userId);
        return user;
    }

    private Set<ZSetOperations.TypedTuple<String>> orderedEntries(ZSetOperations.TypedTuple<String>... entries) {
        return new LinkedHashSet<>(Arrays.asList(entries));
    }

    private ZSetOperations.TypedTuple<String> entry(String value, Double score) {
        return new DefaultTypedTuple<>(value, score);
    }

    private static class TestBlogServiceImpl extends BlogServiceImpl {
        private Set<ZSetOperations.TypedTuple<String>> feedEntries;
        private List<Blog> blogs = Collections.emptyList();
        private Blog blog;
        private Double likeScore;
        private boolean incrementResult;
        private boolean decrementResult;
        private Long loadedUserId;
        private List<Long> loadedBlogIds;
        private List<Blog> enrichedBlogs;
        private Long loadedBlogId;
        private String scoreCheckedKey;
        private Long scoreCheckedUserId;
        private Long incrementedBlogId;
        private Long decrementedBlogId;
        private String addedKey;
        private Long addedUserId;
        private String removedKey;
        private Long removedUserId;

        @Override
        protected Set<ZSetOperations.TypedTuple<String>> queryFeedEntries(Long userId, Long max, Integer offset) {
            this.loadedUserId = userId;
            return feedEntries;
        }

        @Override
        protected List<Blog> loadBlogsByIds(List<Long> ids) {
            this.loadedBlogIds = ids;
            return blogs;
        }

        @Override
        protected void enrichBlogs(List<Blog> blogs) {
            this.enrichedBlogs = blogs;
        }

        @Override
        protected Blog loadBlog(Long id) {
            this.loadedBlogId = id;
            return blog;
        }

        @Override
        protected Double getBlogLikeScore(String key, Long userId) {
            this.scoreCheckedKey = key;
            this.scoreCheckedUserId = userId;
            return likeScore;
        }

        @Override
        protected boolean incrementBlogLike(Long id) {
            this.incrementedBlogId = id;
            return incrementResult;
        }

        @Override
        protected boolean decrementBlogLike(Long id) {
            this.decrementedBlogId = id;
            return decrementResult;
        }

        @Override
        protected void addBlogLikeToCache(String key, Long userId) {
            this.addedKey = key;
            this.addedUserId = userId;
        }

        @Override
        protected void removeBlogLikeFromCache(String key, Long userId) {
            this.removedKey = key;
            this.removedUserId = userId;
        }
    }
}
