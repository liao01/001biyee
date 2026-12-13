package com.jiawa.lyw.identity.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/**
 * 本地演示与端到端测试使用的邮件捕获边界：把验证与重置链接写入本地目录，替代真实发信。
 * 只在显式设置 {@code app.identity.mail-capture-dir} 时装配；{@code prod} 环境拒绝启动，避免绕过邮箱验证。
 */
@Component
@Primary
@ConditionalOnProperty(name = "app.identity.mail-capture-dir")
public final class CapturingIdentityMailGateway implements IdentityMailGateway {
    static final String VERIFICATION = "VERIFY_EMAIL";
    static final String PASSWORD_RESET = "RESET_PASSWORD";

    private final Path directory;

    public CapturingIdentityMailGateway(Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("app.identity.mail-capture-dir must not be set in the prod profile");
        }
        String configured = environment.getRequiredProperty("app.identity.mail-capture-dir");
        if (configured.isBlank()) {
            // 空值会被条件注解视为启用；拒绝启动，避免把链接写进当前工作目录。
            throw new IllegalStateException("app.identity.mail-capture-dir must name a directory when set");
        }
        this.directory = Path.of(configured).toAbsolutePath();
        try {
            Files.createDirectories(directory);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot create mail capture directory", exception);
        }
    }

    @Override
    public void sendVerificationLink(String email, URI link) { capture(VERIFICATION, email, link); }

    @Override
    public void sendPasswordResetLink(String email, URI link) { capture(PASSWORD_RESET, email, link); }

    private void capture(String kind, String email, URI link) {
        String body = "{\"kind\":\"" + kind + "\",\"email\":\"" + json(email)
                + "\",\"link\":\"" + json(link.toASCIIString()) + "\"}\n";
        // 文件名不含邮箱；先写临时文件再原子改名，读取方不会看到半个文件。
        String name = System.currentTimeMillis() + "-" + UUID.randomUUID();
        Path temporary = directory.resolve(name + ".tmp");
        try {
            Files.writeString(temporary, body, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            Files.move(temporary, directory.resolve(name + ".json"), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot capture identity mail", exception);
        }
    }

    private static String json(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (char character : value.toCharArray()) {
            switch (character) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                default -> {
                    if (character < 0x20) escaped.append(String.format("\\u%04x", (int) character));
                    else escaped.append(character);
                }
            }
        }
        return escaped.toString();
    }
}
