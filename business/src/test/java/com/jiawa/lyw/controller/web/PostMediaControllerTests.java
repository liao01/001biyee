package com.jiawa.lyw.controller.web;

import com.jiawa.lyw.config.StorageProperties;
import com.jiawa.lyw.mapper.PostMapperCust;
import com.jiawa.lyw.service.PublicPostImages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PostMediaControllerTests {
    @org.springframework.context.annotation.Configuration
    @EnableWebMvc
    static class MvcConfig { }
    @TempDir Path root;
    @Test void historicalUrlIsVisibleOnlyWhileItsPostIsOpen() throws Exception {
        Files.write(root.resolve("legacy.png"), new byte[]{1,2,3});
        var storage = new StorageProperties(); storage.setUploadDir(root);
        var mapper = mock(PostMapperCust.class);
        when(mapper.countPublicImage("/uploads/legacy.png", "1")).thenReturn(1L, 0L);
        var mvc = MockMvcBuilders.standaloneSetup(new PostMediaController(storage, new PublicPostImages(mapper))).build();
        mvc.perform(get("/uploads/legacy.png")).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/uploads/legacy.png")).andExpect(status().isNotFound());
        mvc.perform(get("/uploads/missing.png")).andExpect(status().isNotFound());
    }

    @Test void deniedPostCannotFallBackToStaticResourcesButAvatarStillWorks() throws Exception {
        Files.write(root.resolve("private.png"), new byte[]{1,2,3});
        Files.createDirectories(root.resolve("avatar"));
        Files.write(root.resolve("avatar/avatar.png"), new byte[]{4,5,6});
        Files.createDirectories(root.resolve("location"));
        Files.writeString(root.resolve("location/notes.txt"), "测试数据");
        Files.write(root.resolve("location/photo.jpg"), new byte[]{7,8,9});
        var storage = new StorageProperties(); storage.setUploadDir(root);
        var mapper = mock(PostMapperCust.class);
        try (var context = new GenericWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            org.springframework.context.annotation.AnnotationConfigUtils.registerAnnotationConfigProcessors(context);
            context.registerBean(StorageProperties.class, () -> storage);
            context.registerBean(PostMapperCust.class, () -> mapper);
            context.registerBean(PublicPostImages.class);
            context.registerBean(MvcConfig.class);
            context.registerBean(PostMediaController.class);
            context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();
            mvc.perform(get("/uploads/private.png")).andExpect(status().isNotFound());
            mvc.perform(get("/uploads/avatar/avatar.png")).andExpect(status().isOk());
            mvc.perform(get("/uploads/location/notes.txt")).andExpect(status().isNotFound());
            mvc.perform(get("/uploads/location/photo.jpg")).andExpect(status().isOk())
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        }
    }
}
