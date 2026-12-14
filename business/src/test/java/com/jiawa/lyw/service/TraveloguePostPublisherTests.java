package com.jiawa.lyw.service;

import com.jiawa.lyw.domain.Post;
import com.jiawa.lyw.mapper.PostMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class TraveloguePostPublisherTests {
    @Test
    void confirmedTravelogueBecomesAnOpenPostUnderTheAuthor() {
        PostMapper mapper = mock(PostMapper.class);
        PostCategoryService categories = mock(PostCategoryService.class);
        var publisher = new TraveloguePostPublisher(mapper, categories, new AtomicLong(900)::incrementAndGet);

        long id = publisher.publish(42, "FOOD", "测试游记", "测试经历");

        var post = ArgumentCaptor.forClass(Post.class);
        verify(categories).requireEnabled("FOOD");
        verify(mapper).insert(post.capture());
        assertEquals(901, id);
        assertEquals(42, post.getValue().getUserId());
        assertEquals("测试游记", post.getValue().getTitle());
        assertEquals("测试经历", post.getValue().getContent());
        assertEquals("1", post.getValue().getStatus());
    }
}
