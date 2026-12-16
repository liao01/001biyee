package com.jiawa.lyw.config;

import com.google.code.kaptcha.text.TextProducer;
import com.google.code.kaptcha.util.Configurable;

import java.security.SecureRandom;

/**
 * 用 {@link SecureRandom} 生成验证码文本。kaptcha 自带的 DefaultTextCreator 使用 java.util.Random，
 * 输出可预测（CVE-2018-18531，上游已停止维护无修复版本）；字符集与长度仍读取 kaptcha 配置。
 */
public class SecureKaptchaTextProducer extends Configurable implements TextProducer {
    private static final SecureRandom RANDOM = new SecureRandom();

    @Override
    public String getText() {
        int length = getConfig().getTextProducerCharLength();
        char[] chars = getConfig().getTextProducerCharString();
        StringBuilder text = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            text.append(chars[RANDOM.nextInt(chars.length)]);
        }
        return text.toString();
    }
}
