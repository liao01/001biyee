package com.jiawa.lyw.discovery.application;

import java.util.List;

/** 搜索索引读取公开帖子文本的接口，由社区模块实现；只返回当前公开的帖子。 */
public interface PublicPostTexts {
    record PublicPostText(long id, String title, String content) { }

    /** 一次最多 100 个编号。 */
    List<PublicPostText> find(List<Long> ids);
}
