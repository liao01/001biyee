package com.jiawa.lyw.identity.infrastructure;

import com.jiawa.lyw.Util.MailUtils;
import org.springframework.stereotype.Component;

import java.net.URI;

@Component
public final class VerificationLinkMailer implements IdentityMailGateway {
    private final MailUtils mail;

    public VerificationLinkMailer(MailUtils mail) { this.mail = mail; }

    @Override
    public void sendVerificationLink(String email, URI link) {
        send(email, link, "验证邮箱", "验证码");
    }

    @Override
    public void sendPasswordResetLink(String email, URI link) {
        send(email, link, "设置新密码", "重置码");
    }

    private void send(String email, URI link, String page, String label) {
        String content;
        if ("https".equalsIgnoreCase(link.getScheme()) || "localhost".equalsIgnoreCase(link.getHost())
                || "127.0.0.1".equals(link.getHost()) || "[::1]".equals(link.getHost())) {
            content = "请在链接有效期内<a href=\"" + escaped(link) + "\">" + page + "</a>。";
        } else {
            String query = link.getRawQuery();
            if (query == null || !query.matches("token=[A-Za-z0-9_-]+")) {
                throw new IllegalArgumentException("Invalid identity mail token");
            }
            content = "请打开旅分享，在“" + page + "”页面粘贴以下一次性" + label + "：<p><code>"
                    + query.substring("token=".length()) + "</code></p>请勿转发或分享。";
        }
        mail.sendMail(email, content + "如果不是本人操作，请忽略此邮件。", "旅分享 · " + page);
    }

    private String escaped(URI link) {
        return link.toASCIIString().replace("&", "&amp;").replace("\"", "&quot;")
                .replace("<", "&lt;").replace(">", "&gt;");
    }
}
