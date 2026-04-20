package com.peerpick.service.impl;

import com.peerpick.dto.Result;
import com.peerpick.dto.UserDTO;
import com.peerpick.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FollowServiceImplTest {

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void followRejectsWhenUserIsNotLoggedIn() {
        TestFollowServiceImpl service = new TestFollowServiceImpl();

        Result result = service.follow(2L, true);

        assertFalse(result.getSuccess());
        assertEquals("请先登录", result.getErrorMsg());
    }

    @Test
    void followRejectsMissingFollowUserId() {
        TestFollowServiceImpl service = new TestFollowServiceImpl();
        UserHolder.saveUser(createUser(1L));

        Result result = service.follow(null, true);

        assertFalse(result.getSuccess());
        assertEquals("关注用户不能为空", result.getErrorMsg());
    }

    @Test
    void followRejectsSelfFollow() {
        TestFollowServiceImpl service = new TestFollowServiceImpl();
        UserHolder.saveUser(createUser(1L));

        Result result = service.follow(1L, true);

        assertFalse(result.getSuccess());
        assertEquals("不能关注自己", result.getErrorMsg());
    }

    @Test
    void followReturnsSuccessWithoutSavingWhenRelationAlreadyExists() {
        TestFollowServiceImpl service = new TestFollowServiceImpl();
        service.hasRelation = true;
        UserHolder.saveUser(createUser(1L));

        Result result = service.follow(2L, true);

        assertTrue(result.getSuccess());
        assertEquals(1L, service.queriedUserId);
        assertEquals(2L, service.queriedFollowUserId);
        assertNull(service.savedUserId);
        assertNull(service.addedKey);
    }

    @Test
    void unfollowReturnsSuccessWithoutDeletingWhenRelationDoesNotExist() {
        TestFollowServiceImpl service = new TestFollowServiceImpl();
        service.hasRelation = false;
        UserHolder.saveUser(createUser(1L));

        Result result = service.follow(2L, false);

        assertTrue(result.getSuccess());
        assertEquals(1L, service.queriedUserId);
        assertEquals(2L, service.queriedFollowUserId);
        assertNull(service.removedUserId);
        assertNull(service.removedKey);
    }

    @Test
    void followSavesAndUpdatesCacheForNewRelation() {
        TestFollowServiceImpl service = new TestFollowServiceImpl();
        service.hasRelation = false;
        service.saveResult = true;
        UserHolder.saveUser(createUser(1L));

        Result result = service.follow(2L, true);

        assertTrue(result.getSuccess());
        assertEquals(1L, service.savedUserId);
        assertEquals(2L, service.savedFollowUserId);
        assertEquals("follows:1", service.addedKey);
        assertEquals(2L, service.addedFollowUserId);
    }

    @Test
    void unfollowRemovesAndUpdatesCacheForExistingRelation() {
        TestFollowServiceImpl service = new TestFollowServiceImpl();
        service.hasRelation = true;
        service.removeResult = true;
        UserHolder.saveUser(createUser(1L));

        Result result = service.follow(2L, false);

        assertTrue(result.getSuccess());
        assertEquals(1L, service.removedUserId);
        assertEquals(2L, service.removedFollowUserId);
        assertEquals("follows:1", service.removedKey);
        assertEquals(2L, service.removedCacheFollowUserId);
    }

    private UserDTO createUser(Long userId) {
        UserDTO user = new UserDTO();
        user.setId(userId);
        return user;
    }

    private static class TestFollowServiceImpl extends FollowServiceImpl {
        private boolean hasRelation;
        private boolean saveResult;
        private boolean removeResult;
        private Long queriedUserId;
        private Long queriedFollowUserId;
        private Long savedUserId;
        private Long savedFollowUserId;
        private Long removedUserId;
        private Long removedFollowUserId;
        private String addedKey;
        private Long addedFollowUserId;
        private String removedKey;
        private Long removedCacheFollowUserId;

        @Override
        protected boolean hasFollowRelation(Long userId, Long followUserId) {
            this.queriedUserId = userId;
            this.queriedFollowUserId = followUserId;
            return hasRelation;
        }

        @Override
        protected boolean saveFollowRelation(Long userId, Long followUserId) {
            this.savedUserId = userId;
            this.savedFollowUserId = followUserId;
            return saveResult;
        }

        @Override
        protected boolean removeFollowRelation(Long userId, Long followUserId) {
            this.removedUserId = userId;
            this.removedFollowUserId = followUserId;
            return removeResult;
        }

        @Override
        protected void addFollowCache(String key, Long followUserId) {
            this.addedKey = key;
            this.addedFollowUserId = followUserId;
        }

        @Override
        protected void removeFollowCache(String key, Long followUserId) {
            this.removedKey = key;
            this.removedCacheFollowUserId = followUserId;
        }
    }
}
