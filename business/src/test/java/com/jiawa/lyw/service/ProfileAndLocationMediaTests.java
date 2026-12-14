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
        assertThrows(BusinessException.class, () -> service.uploadUserAvatar("data:image/png;base64,AA=="));
        try (var paths = Files.walk(root)) { assertFalse(paths.anyMatch(Files::isRegularFile)); }
        String url = service.uploadUserAvatar(PostImageInputTests.png());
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

    private byte[] pngBytes() {
        return Base64.getDecoder().decode(PostImageInputTests.png().split(",")[1]);
    }
}
