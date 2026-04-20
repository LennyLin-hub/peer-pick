package com.peerpick.service;

import com.peerpick.dto.Result;
import com.peerpick.entity.BlogComments;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IBlogCommentsService extends IService<BlogComments> {

    Result saveComment(BlogComments blogComments);

    Result queryBlogComments(Long blogId, Integer current, Long parentId);
}
