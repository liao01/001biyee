package com.jiawa.lyw.service;

import com.jiawa.lyw.config.StorageProperties;
import com.jiawa.lyw.exception.BusinessException;
import com.jiawa.lyw.mapper.LocationImageMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProfileAndLocationMediaTests {
    @TempDir Path root;

    private StorageProperties storage() {
        var storage = new StorageProperties();
        storage.setUploadDir(root);
        return storage;
    }

    @Test void avatarRequiresACompleteLocalImage() throws Exception {
        var service = new UserProFileService();
        ReflectionTestUtils.setField(service, "storageProperties", storage());
        assertThrows(BusinessException.class, () -> service.uploadUserAvatar(7L, "data:image/png;base64,AA=="));
        try (var paths = Files.walk(root)) { assertFalse(paths.anyMatch(Files::isRegularFile)); }
        String url = service.uploadUserAvatar(7L, PostImageInputTests.png());
        assertTrue(url.startsWith("/uploads/avatar/"));
        assertArrayEquals(pngBytes(), Files.readAllBytes(root.resolve(url.substring("/uploads/".length()))));
    }

    @Test void locationImagesUseDecodedFormatAndRejectInvalidBatchesBeforeStorage() throws Exception {
        var service = new MapService();
        var mapper = mock(LocationImageMapper.class);
        ReflectionTestUtils.setField(service, "storageProperties", storage());
        ReflectionTestUtils.setField(service, "locationImageMapper", mapper);
        var valid = new MockMultipartFile("files", "photo.jpg", "image/png", pngBytes());
        var invalid = new MockMultipartFile("files", "photo.png", "image/png", new byte[]{0});
        assertThrows(BusinessException.class, () -> service.uploadImages(12L, new MultipartFile[]{valid, invalid}, "测试数据"));
        verifyNoInteractions(mapper);
        try (var paths = Files.walk(root)) { assertFalse(paths.anyMatch(Files::isRegularFile)); }
        String url = service.uploadImages(12L, new MultipartFile[]{valid}, "测试数据").get(0);
        assertTrue(url.startsWith("/uploads/location/") && url.endsWith(".png"));
        assertArrayEquals(pngBytes(), Files.readAllBytes(root.resolve(url.substring("/uploads/".length()))));
    }

    @Test void rollbackRemovesOnlyNewImage() throws Exception {
        Path old = Files.write(root.resolve("old.png"), pngBytes());
        TransactionSynchronizationManager.initSynchronization();
        try {
            Path created = root.resolve(ImageFiles.write(root, PostImageInput.decode(PostImageInputTests.png())));
            assertTrue(Files.exists(created));
            TransactionSynchronizationManager.getSynchronizations().forEach(
                    callback -> callback.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            assertFalse(Files.exists(created));
            assertArrayEquals(pngBytes(), Files.readAllBytes(old));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test void postImagesNeverFetchUrlsAndFailBeforeAnyWrite() throws Exception {
        var service = new PostService();
        var posts = mock(com.jiawa.lyw.mapper.PostMapper.class);
        var images = mock(com.jiawa.lyw.mapper.PostImageMapper.class);
        ReflectionTestUtils.setField(service, "postCategoryService", mock(PostCategoryService.class));
        ReflectionTestUtils.setField(service, "postMapper", posts);
        ReflectionTestUtils.setField(service, "postImageMapper", images);
        ReflectionTestUtils.setField(service, "storageProperties", storage());
        Path secret = Files.writeString(root.resolve("outside.txt"), "isolated-test-content");
        for (String source : new String[]{secret.toUri().toString(), secret.toUri() + "#x.png", "http://127.0.0.1:9/a.png"}) {
            var req = new com.jiawa.lyw.req.PostReq();
            var image = new com.jiawa.lyw.req.PostReq.PostImage();
            image.setImageUrl(source);
            image.setSeq(1);
            req.setTitle("测试数据");
            req.setImages(java.util.List.of(image));
            assertThrows(BusinessException.class, () -> service.savePost(req));
        }
        verifyNoInteractions(posts, images);
        try (var paths = Files.walk(root)) { assertEquals(1, paths.filter(Files::isRegularFile).count()); }
    }

    @Test void profileKeepsOwnAvatarButRejectsForeignValues() {
        var service = new UserProFileService();
        var profiles = mock(com.jiawa.lyw.mapper.UserProfileMapper.class);
        var existing = new com.jiawa.lyw.domain.UserProfile();
        existing.setAvatar("/uploads/avatar/own.png");
        when(profiles.selectByExample(any())).thenReturn(java.util.List.of(existing));
        ReflectionTestUtils.setField(service, "userProfileMapper", profiles);
        ReflectionTestUtils.setField(service, "storageProperties", storage());
        ReflectionTestUtils.setField(service, "memberMapper", mock(com.jiawa.lyw.mapper.MemberMapper.class));
        var foreign = new com.jiawa.lyw.req.UserProfileReq();
        foreign.setAvatar("file:///etc/hostname");
        foreign.setGender((byte) 0);
        assertThrows(BusinessException.class, () -> callSave(service, foreign));
        verify(profiles, never()).updateByExampleSelective(any(), any());
        var own = new com.jiawa.lyw.req.UserProfileReq();
        own.setAvatar("/uploads/avatar/own.png");
        own.setGender((byte) 0);
        callSave(service, own);
        verify(profiles).updateByExampleSelective(argThat(p -> p.getAvatar() == null), any());
    }

    private static void callSave(UserProFileService service, com.jiawa.lyw.req.UserProfileReq req) {
        var member = new com.jiawa.lyw.resp.MemberLoginResp();
        member.setId(7L);
        com.jiawa.lyw.context.LoginMemberContext.setMember(member);
        try { service.insertUserProfile(req); }
        finally { com.jiawa.lyw.context.LoginMemberContext.removeMember(); }
    }

    private byte[] pngBytes() {
        return Base64.getDecoder().decode(PostImageInputTests.png().split(",")[1]);
    }
}
