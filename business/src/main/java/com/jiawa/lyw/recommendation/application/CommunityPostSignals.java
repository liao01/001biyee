package com.jiawa.lyw.recommendation.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 推荐读取会员社区行为的接口，由社区模块实现；只返回聚合到分类或达到阈值的结果，不返回其他会员身份。 */
public interface CommunityPostSignals {
    record CategoryActivity(String code, Instant at) { }
    enum Interaction { LIKE, FAVORITE }

    List<CategoryActivity> viewed(long memberId, Instant after, Instant through);
    List<CategoryActivity> interacted(long memberId, Interaction interaction, Instant after, Instant through);
    /** 只返回点赞或收藏人数达到阈值的公开帖子热度。 */
    Map<Long, Integer> popularity(List<Long> publicPostIds);
}
