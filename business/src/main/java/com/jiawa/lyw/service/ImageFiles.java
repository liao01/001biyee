package com.jiawa.lyw.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** Persist only validated images and compensate failed database transactions. */
final class ImageFiles {
    private static final Logger LOG = LoggerFactory.getLogger(ImageFiles.class);
    private ImageFiles() { }

    static String write(Path directory, PostImageInput.Image image) throws IOException {
        Files.createDirectories(directory);
        String name = UUID.randomUUID().toString().replace("-", "") + image.suffix();
        Path file = Files.createFile(directory.resolve(name));
        try {
            Files.write(file, image.bytes(), StandardOpenOption.WRITE);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCompletion(int status) {
                        if (status != STATUS_COMMITTED) remove(file);
                    }
                });
            }
            return name;
        } catch (IOException | RuntimeException failure) {
            remove(file);
            throw failure;
        }
    }

    private static void remove(Path file) {
        try { Files.deleteIfExists(file); }
        catch (IOException error) { LOG.warn("回滚图片清理失败，文件编号 {}", file.getFileName()); }
    }
}
