package com.jiawa.lyw.identity.infrastructure;

import com.jiawa.lyw.Util.MailUtils;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class VerificationLinkMailerTests {
    private final MailUtils mail = mock(MailUtils.class);
    private final VerificationLinkMailer sender = new VerificationLinkMailer(mail);
    private final String email = "mobile@example.test";

    @Test
    void publicHttpOnlySendsPasteableCodes() {
        sender.sendVerificationLink(email, URI.create("http://example.test/travel/verify-email?token=test_1-A"));
        sender.sendPasswordResetLink(email, URI.create("http://192.0.2.10/travel/reset-password?token=test_2-B"));
        var body = ArgumentCaptor.forClass(String.class);
        verify(mail, times(2)).sendMail(eq(email), body.capture(), anyString());
        assertThat(body.getAllValues().get(0)).contains("验证邮箱", "<code>test_1-A</code>").doesNotContain("http", "href");
        assertThat(body.getAllValues().get(1)).contains("设置新密码", "<code>test_2-B</code>").doesNotContain("http", "href");
    }

    @Test
    void httpsAndLocalDevelopmentPreserveFullLinks() {
        for (String base : new String[]{"https://example.test/travel", "http://localhost:5173"}) {
            String url = base + "/verify-email?token=test_1-A";
            sender.sendVerificationLink(email, URI.create(url));
            verify(mail).sendMail(eq(email), contains("href=\"" + url + "\""), anyString());
        }
    }

    @Test
    void malformedQueryIsNeverSentAsCode() {
        assertThrows(IllegalArgumentException.class, () -> sender.sendPasswordResetLink(email,
                URI.create("http://example.test/reset-password?token=demo&extra=1")));
        verifyNoInteractions(mail);
    }
}
