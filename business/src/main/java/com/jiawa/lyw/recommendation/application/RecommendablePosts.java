package com.jiawa.lyw.recommendation.application;

import java.util.List;

/** 推荐读取公开游记帖子摘要的接口，由社区模块实现；只返回当前公开的帖子。 */
public interface RecommendablePosts {
    record RecommendablePost(long id, String title, String content, String category) { }

    /** 一次最多 100 个编号；正文最多返回 2000 字。 */
    List<RecommendablePost> find(List<Long> ids);
}
