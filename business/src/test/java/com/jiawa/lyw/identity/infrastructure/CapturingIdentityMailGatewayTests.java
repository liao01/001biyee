package com.jiawa.lyw.identity.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CapturingIdentityMailGatewayTests {
    @TempDir Path directory;

    @Test
    void capturesLinksAsOneJsonFilePerMailWithoutTheEmailInTheFileName() throws Exception {
        var gateway = new CapturingIdentityMailGateway(environment(directory));
        gateway.sendVerificationLink("demo+\"quoted\"@example.test", URI.create("http://localhost:5173/verify-email?token=abc"));
        gateway.sendPasswordResetLink("demo@example.test", URI.create("http://localhost:5173/reset-password?token=def"));

        List<Path> files;
        try (var stream = Files.list(directory)) { files = stream.sorted().toList(); }
        assertThat(files).hasSize(2).allSatisfy(file -> {
            assertThat(file.getFileName().toString()).endsWith(".json").doesNotContain("example");
        });
        var mails = files.stream().map(this::read).toList();
        assertThat(mails).extracting(mail -> (Object) mail.get("kind")).containsExactlyInAnyOrder("VERIFY_EMAIL", "RESET_PASSWORD");
        assertThat(mails).anySatisfy(mail -> {
            assertThat(mail.get("email")).isEqualTo("demo+\"quoted\"@example.test");
            assertThat(mail.get("link")).isEqualTo("http://localhost:5173/verify-email?token=abc");
        });
    }

    @Test
    void refusesABlankDirectoryInsteadOfWritingToTheWorkingDirectory() {
        assertThrows(IllegalStateException.class,
                () -> new CapturingIdentityMailGateway(new MockEnvironment().withProperty("app.identity.mail-capture-dir", " ")));
    }

    @Test
    void refusesToStartInTheProdProfile() {
        MockEnvironment environment = environment(directory);
        environment.setActiveProfiles("prod");
        assertThrows(IllegalStateException.class, () -> new CapturingIdentityMailGateway(environment));
    }

    @Test
    void isOnlyRegisteredWhenTheCaptureDirectoryIsConfiguredAndThenWinsOverRealMail() {
        var runner = new ApplicationContextRunner().withUserConfiguration(Gateways.class);
        runner.run(context -> assertThat(context.getBean(IdentityMailGateway.class)).isInstanceOf(RealMail.class));
        runner.withPropertyValues("app.identity.mail-capture-dir=" + directory)
                .run(context -> assertThat(context.getBean(IdentityMailGateway.class)).isInstanceOf(CapturingIdentityMailGateway.class));
    }

    private Map<String, Object> read(Path file) {
        try { return new ObjectMapper().readValue(Files.readString(file), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { }); }
        catch (Exception exception) { throw new AssertionError(exception); }
    }

    private static MockEnvironment environment(Path directory) {
        return new MockEnvironment().withProperty("app.identity.mail-capture-dir", directory.toString());
    }

    static final class RealMail implements IdentityMailGateway {
        public void sendVerificationLink(String email, URI link) { throw new AssertionError("real mail must not be used"); }
        public void sendPasswordResetLink(String email, URI link) { throw new AssertionError("real mail must not be used"); }
    }

    @Configuration
    @Import(CapturingIdentityMailGateway.class)
    static class Gateways {
        @Bean RealMail realMail() { return new RealMail(); }
    }
}
